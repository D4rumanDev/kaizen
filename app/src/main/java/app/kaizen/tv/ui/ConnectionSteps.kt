package app.kaizen.tv.ui

import app.kaizen.bypass.BypassStatus
import app.kaizen.commons.ClockCheck
import app.kaizen.commons.NetworkState
import app.kaizen.commons.warp.WarpTunnel

/** Los pasos de la ruta de la conexión que enseña «Fuentes», en el orden del diagrama de `docs/wiki/red-dns-tls-proxy.md`. */
internal enum class StepId(val title: String) {
    CLOCK("1 · Hora"),
    NETWORK("2 · Conexión"),
    DNS("3 · DNS de casa"),
    BLOCKS("4 · Bloqueos"),
    CLOUDFLARE("5 · Cloudflare"),
    WARP("6 · WARP")
}

/** Lo que hace pulsar la tarjeta de un paso: una sola cosa, la que comprueba y arregla ese paso. */
internal enum class StepAction { OPEN_DATE_SETTINGS, RETRY_NETWORK, CHECK_DNS, REPAIR_BLOCKS, BYPASS, CYCLE_WARP }

/** Un paso ya calculado: piloto, una línea de estado (como mucho dos en pantalla) y qué hace al pulsarlo. */
internal data class StepState(val id: StepId, val health: SourcesHealth, val text: String, val action: StepAction)

/**
 * Todo lo que hace falta saber para pintar la ruta, sin Android: así se prueba. Lo que vale null es «aún sin medir» (o, en [blocked], «no se pudo consultar»).
 */
internal data class ChainInput(
    val clock: ClockCheck.Status,
    val network: NetworkState.Mode,
    val transport: String?,
    /** Webs que el DNS de la red no resuelve o filtra; vacío si todas bien; null si no se ha comprobado. */
    val dnsFailing: List<String>?,
    /** Fuentes cuya IP bloquea ahora el operador. */
    val blocked: Set<String>?,
    val watching: Boolean,
    /** De las bloqueadas, cuántas responden ahora (por otra IP o por el túnel) y cuántas se han medido. */
    val rescued: Int,
    val measured: Int,
    val bypass: BypassStatus.Snapshot,
    val warp: WarpTunnel.Snapshot?
)

/**
 * La ruta como seis pasos. Un paso que depende de otro que falla no se mide: queda «Esperando» (guion) en vez de fallar también, para que se vea cuál es el
 * primero que hay que arreglar. Sin conexión esperan DNS, bloqueos y Cloudflare; con la hora mal espera además Cloudflare (los certificados no valdrían).
 */
internal fun buildSteps(input: ChainInput, now: Long = System.currentTimeMillis()): List<StepState> {
    val online = input.network == NetworkState.Mode.ONLINE
    val clockBad = input.clock.state == ClockCheck.State.SKEWED || input.clock.state == ClockCheck.State.CERTIFICATE
    fun waiting(id: StepId, action: StepAction, reason: String) = StepState(id, SourcesHealth.WAITING, reason, action)

    val clock = when (input.clock.state) {
        ClockCheck.State.UNKNOWN -> StepState(StepId.CLOCK, SourcesHealth.CHECKING, "Sin medir todavía", StepAction.OPEN_DATE_SETTINGS)
        ClockCheck.State.OK -> StepState(StepId.CLOCK, SourcesHealth.OK, ClockCheck.brief(input.clock), StepAction.OPEN_DATE_SETTINGS)
        else -> StepState(StepId.CLOCK, SourcesHealth.DOWN, ClockCheck.brief(input.clock), StepAction.OPEN_DATE_SETTINGS)
    }
    val (netHealth, netText) = networkSummary(input.network, input.transport)
    val network = StepState(StepId.NETWORK, netHealth, netText, StepAction.RETRY_NETWORK)

    val dns = when {
        !online -> waiting(StepId.DNS, StepAction.CHECK_DNS, "Esperando a la conexión")
        input.dnsFailing == null -> StepState(StepId.DNS, SourcesHealth.CHECKING, "Sin comprobar", StepAction.CHECK_DNS)
        input.dnsFailing.isEmpty() -> StepState(StepId.DNS, SourcesHealth.OK, "Tu DNS responde", StepAction.CHECK_DNS)
        else -> StepState(StepId.DNS, SourcesHealth.PARTIAL, "No resuelve ${input.dnsFailing.first()}${if (input.dnsFailing.size > 1) " y ${input.dnsFailing.size - 1} más" else ""} (¿filtro o dominio caído?)", StepAction.CHECK_DNS)
    }

    val blocks = when {
        !online -> waiting(StepId.BLOCKS, StepAction.REPAIR_BLOCKS, "Esperando a la conexión")
        !input.watching -> StepState(StepId.BLOCKS, SourcesHealth.CHECKING, "Aviso apagado · pulsa para encenderlo y arreglar", StepAction.REPAIR_BLOCKS)
        input.blocked == null -> StepState(StepId.BLOCKS, SourcesHealth.CHECKING, "No se pudo consultar (¿tu DNS filtra hayahora.futbol?)", StepAction.REPAIR_BLOCKS)
        input.blocked.isEmpty() -> StepState(StepId.BLOCKS, SourcesHealth.OK, "Sin bloqueo en tus fuentes activas", StepAction.REPAIR_BLOCKS)
        input.rescued >= input.blocked.size -> StepState(StepId.BLOCKS, SourcesHealth.PARTIAL, "${input.blocked.size} bloqueadas por LaLiga · todas responden por otro camino", StepAction.REPAIR_BLOCKS)
        input.measured < input.blocked.size -> StepState(StepId.BLOCKS, SourcesHealth.PARTIAL, "${input.blocked.size} bloqueadas por LaLiga · pulsa para comprobarlas y arreglar", StepAction.REPAIR_BLOCKS)
        else -> StepState(StepId.BLOCKS, SourcesHealth.DOWN, "${input.blocked.size - input.rescued} de ${input.blocked.size} bloqueadas sin respuesta", StepAction.REPAIR_BLOCKS)
    }

    val cloudflare = when {
        !online -> waiting(StepId.CLOUDFLARE, StepAction.BYPASS, "Esperando a la conexión")
        clockBad -> waiting(StepId.CLOUDFLARE, StepAction.BYPASS, "Esperando a que la hora sea correcta")
        else -> bypassSummary(input.bypass, now).let { (health, text) -> StepState(StepId.CLOUDFLARE, health, text, StepAction.BYPASS) }
    }

    val warp = warpSummary(input.warp).let { (health, text) -> StepState(StepId.WARP, health, text, StepAction.CYCLE_WARP) }
    return listOf(clock, network, dns, blocks, cloudflare, warp)
}

/** El primer paso que falla de verdad (rojo o sin conexión); un aviso o un paso en espera no cuenta. Null si todo va. */
internal fun firstFailing(steps: List<StepState>): StepState? = steps.firstOrNull { it.health == SourcesHealth.DOWN || it.health == SourcesHealth.OFFLINE }

/**
 * La banda de resultado de «Comprobar y solucionar todo»: dónde se paró y por qué; «Todo listo» solo si no hay ningún aviso y responden todas las fuentes activas;
 * si no, qué queda (el recorrido llega hasta el paso 4: Cloudflare y WARP se miran pulsando su tarjeta).
 */
internal fun chainBanner(steps: List<StepState>, responding: Int, total: Int): String {
    val failing = firstFailing(steps)
    if (failing != null) return "Parado en el paso ${failing.id.ordinal + 1}: ${failing.text}"
    val warning = steps.firstOrNull { it.health == SourcesHealth.PARTIAL }
    return if (warning == null && responding >= total) "Todo listo: $responding de $total fuentes responden"
    else "Sin fallos en los pasos 1 a 4 · $responding de $total fuentes responden" + (warning?.let { " · aviso en ${it.id.title.substringAfter(" · ")}" } ?: "")
}
