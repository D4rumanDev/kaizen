package app.kaizen.tv.ui

import app.kaizen.commons.ConnectionDoctor
import app.kaizen.commons.HostGate
import app.kaizen.commons.NetworkState
import kotlin.time.Duration.Companion.milliseconds

/** Estado de una fuente tal como lo pinta su tarjeta de «Fuentes»: piloto y texto. */
internal data class SourceState(val health: SourcesHealth, val text: String)

/** Por encima de esto una fuente que responde se marca como lenta (con el piloto de aviso). */
internal val SLOW_SOURCE = 1500.milliseconds

/**
 * Qué dice la tarjeta de una fuente. El piloto y el texto salen del mismo dato (antes el piloto solo miraba las pausas y los fallos,
 * y hasta que terminaba la primera medición ponía «Activa», un texto que a los segundos desaparecía). Mientras se mide, [measuring],
 * no pone texto y deja el piloto neutro; una fuente lenta o con un error HTTP lleva el piloto de aviso aunque responda.
 * [clock] da formato a una hora.
 */
internal fun sourceState(
    active: Boolean,
    pausedUntil: Long,
    result: HostGate.CheckResult?,
    failure: Pair<Long, String>?,
    measuring: Boolean,
    clock: (Long) -> String,
    laLiga: Boolean = false,
    network: NetworkState.Mode = NetworkState.Mode.ONLINE,
    route: ConnectionDoctor.Route = ConnectionDoctor.Route.NETWORK
): SourceState = when {
    !active -> SourceState(SourcesHealth.OK, "✖ Desactivada")
    // Sin Internet manda sobre todo lo demás: ni se mide ni se pausa, y no es culpa de la fuente (antes salía «No responde» o «En pausa»).
    network == NetworkState.Mode.NO_INTERNET -> SourceState(SourcesHealth.OFFLINE, "Sin Internet · se usa lo guardado")
    network == NetworkState.Mode.OFFLINE_MANUAL -> SourceState(SourcesHealth.OFFLINE, "Modo sin conexión · se usa lo guardado")
    // El operador bloquea la IP de la fuente por un partido (hayahora.futbol) y la medición no ha conseguido llegar: se dice, en vez de «no responde» o «en pausa».
    // Si la medición responde (por otra IP o por el túnel), se enseña como cualquier otra fuente, con su camino.
    laLiga && result?.ok != true && !measuring -> SourceState(SourcesHealth.DOWN, "Bloqueo de LaLiga (E23) · pulsa «Arreglar conexión» o espera al final del partido")
    pausedUntil > 0 -> SourceState(SourcesHealth.DOWN, "En pausa hasta ${clock(pausedUntil)}")
    result?.ok == true && (result.code ?: 0) >= 400 -> SourceState(SourcesHealth.PARTIAL, "Responde con error HTTP ${result.code} · ${result.millis} ms${via(route)}")
    result?.ok == true && result.millis > SLOW_SOURCE.inWholeMilliseconds -> SourceState(SourcesHealth.PARTIAL, "Lenta · ${result.millis} ms${via(route)}")
    result?.ok == true -> SourceState(SourcesHealth.OK, "Responde · ${result.millis} ms${via(route)}")
    result != null -> SourceState(SourcesHealth.DOWN, "No responde${ConnectionDoctor.explain(result.error)?.let { " ($it)" } ?: ""}")
    // Fallo reciente sin pausa: no responde del todo bien, aunque aún se use.
    failure != null -> SourceState(SourcesHealth.PARTIAL, "⚠ Fallo a las ${clock(failure.first)}: ${failure.second.take(80)}")
    // Midiendo: sin texto (el círculo vacío basta; un «Midiendo…» que desaparece a los segundos solo distrae).
    measuring -> SourceState(SourcesHealth.CHECKING, "")
    else -> SourceState(SourcesHealth.CHECKING, "Sin medir · pulsa «Comprobar todas»")
}

/** « · por otra IP de Cloudflare»: por qué camino se llega, si no es la red tal cual (así se ve que un bloqueo se está rodeando); vacío si va por la red. */
private fun via(route: ConnectionDoctor.Route) = if (route == ConnectionDoctor.Route.NETWORK) "" else " · ${route.label}"

/** Resumen de todas las fuentes activas para la tarjeta «Comprobar todas»: cuántas responden bien de las que se han medido. */
internal fun sourcesSummary(states: List<SourceState>): String {
    if (states.any { it.health == SourcesHealth.OFFLINE }) return "Sin conexión: se usa lo guardado"
    val measured = states.filter { it.health != SourcesHealth.CHECKING }
    if (states.isEmpty()) return ""
    if (measured.isEmpty()) return ""
    val good = measured.count { it.health == SourcesHealth.OK }
    return "$good de ${states.size} responden bien"
}
