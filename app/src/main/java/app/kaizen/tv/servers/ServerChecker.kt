package app.kaizen.tv.servers

import app.kaizen.commons.HostGate
import app.kaizen.commons.KaizenSettings
import app.kaizen.videoservers.Server
import app.kaizen.videoservers.ServerResolver
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

/** Qué servidores de la petición no sirven ahora (rotos o en pausa) y la comprobación de cada lista. */
internal class ServerChecker(private val attempts: ServerAttempts) {
    /**
     * Estado de la comprobación de cada lista por la cabeza (ver [ServerResolver.dropBrokenLeading]), por identidad
     * (SUB y DUB son listas distintas): false = en curso, true = hecha. Quien llega con la comprobación en curso no pinta;
     * pinta la propia comprobación al terminar.
     */
    private val listChecks = java.util.Collections.synchronizedMap(java.util.IdentityHashMap<List<Server>, Boolean>())

    /** Servidores que fallaron la comprobación: al volver a una lista ya comprobada (SUB/DUB) no se prueban otra vez. */
    private val brokenServers = java.util.Collections.synchronizedSet(HashSet<Server>())

    /**
     * Servidores de la lista actual que no se ofrecen: los que [HostGate] tiene en pausa (por familia, ver [HostGate.serverKey]) y
     * los que han fallado en esta petición. Salen al final de su grupo en «Selecciona servidor», con el icono de aviso, y se pueden elegir. Cada lista (SUB/DUB) tiene los suyos.
     */
    private val disabledServers = java.util.Collections.synchronizedList(ArrayList<Server>())

    /** Los apartados de la lista actual. */
    val disabled: List<Server> get() = disabledServers.toList()

    /** Cambió de lista (SUB/DUB): cada una tiene sus apartados. */
    fun newList() = disabledServers.clear()

    /** Saca de [servers] los que fallaron antes o están en pausa: no se comprueban (cada intento cuesta hasta [CHECK_TIMEOUT]) y salen al final, con el aviso. */
    fun setAsideUnusable(servers: MutableList<Server>) {
        val aside = servers.filter { it in brokenServers || HostGate.isDown(HostGate.serverKey(it.name)) }
        aside.forEach(::setAside)
        servers.removeAll(aside.toSet())
    }

    /** Falló en esta petición: no se vuelve a comprobar y sale deshabilitado. */
    fun setBroken(server: Server) {
        brokenServers += server
        setAside(server)
    }

    private fun setAside(server: Server) {
        synchronized(disabledServers) { if (disabledServers.none { it === server }) disabledServers += server }
    }

    /** Un servidor que se ha podido abrir vuelve a la lista de los buenos ([servers]): ya no se aparta ni se da por roto. */
    fun clearBroken(server: Server, servers: MutableList<Server>) {
        brokenServers -= server
        synchronized(disabledServers) { disabledServers.removeAll { it === server } }
        // Si venía de los apartados, vuelve a la lista de los buenos: si el usuario cancela las calidades o falla la reproducción, la lista lo ofrece.
        if (servers.none { it === server }) servers.add(server)
    }

    /** Hasta cuándo está en pausa un servidor; null si solo falló ahora (el icono de aviso ya lo dice). */
    fun pauseNote(server: Server): String? {
        val until = HostGate.downUntil(HostGate.serverKey(server.name))
        if (until == 0L) return null
        val pattern = if (KaizenSettings.clock24h) "HH:mm" else "h:mm a"
        return "en pausa hasta ${java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(java.util.Date(until))}"
    }

    /** null = [list] sin comprobar; false = comprobándose; true = comprobada. */
    fun state(list: List<Server>): Boolean? = listChecks[list]

    fun started(list: List<Server>) {
        listChecks[list] = false
    }

    /**
     * Comprueba [list] por la cabeza y aparta los que no funcionan; [onTrying] avisa de cuál se prueba (y cuántos van). Devuelve si queda alguno.
     * Solo se aparta de esta lista: un fallo puntual o un timeout no borra el servidor recordado.
     */
    suspend fun check(list: MutableList<Server>, onTrying: (server: Server, tried: Int, total: Int) -> Unit): Boolean {
        val total = list.size
        var tried = 0
        val anyLeft = ServerResolver.dropBrokenLeading(list, app.kaizen.commons.Tuning.patient(CHECK_TIMEOUT), onTrying = { onTrying(it, ++tried, total) }) {
            setBroken(it)
            attempts.droppedByCheck(it)
        }
        listChecks[list] = true
        return anyLeft
    }

    private companion object {
        /** Tiempo máximo para comprobar un servidor antes de darlo por caído. */
        val CHECK_TIMEOUT = 10.seconds
    }
}
