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

/** Un paso ya calculado: piloto y una línea de estado (como mucho dos en pantalla). */
internal data class StepState(val id: StepId, val health: SourcesHealth, val text: String)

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
    fun waiting(id: StepId, reason: String) = StepState(id, SourcesHealth.WAITING, reason)

    val clock = when (input.clock.state) {
        ClockCheck.State.UNKNOWN -> StepState(StepId.CLOCK, SourcesHealth.CHECKING, "Sin medir todavía")
        ClockCheck.State.OK -> StepState(StepId.CLOCK, SourcesHealth.OK, ClockCheck.brief(input.clock))
        else -> StepState(StepId.CLOCK, SourcesHealth.DOWN, ClockCheck.brief(input.clock))
    }
    val (netHealth, netText) = networkSummary(input.network, input.transport)
    val network = StepState(StepId.NETWORK, netHealth, netText)

    val dns = when {
        !online -> waiting(StepId.DNS, "Esperando a la conexión")
        input.dnsFailing == null -> StepState(StepId.DNS, SourcesHealth.CHECKING, "Sin comprobar")
        input.dnsFailing.isEmpty() -> StepState(StepId.DNS, SourcesHealth.OK, "Tu DNS responde")
        else -> StepState(StepId.DNS, SourcesHealth.PARTIAL, "No resuelve ${input.dnsFailing.first()}${if (input.dnsFailing.size > 1) " y ${input.dnsFailing.size - 1} más" else ""} (¿filtro o dominio caído?)")
    }

    val blocks = when {
        !online -> waiting(StepId.BLOCKS, "Esperando a la conexión")
        !input.watching -> StepState(StepId.BLOCKS, SourcesHealth.CHECKING, "Aviso apagado · pulsa para encenderlo y arreglar")
        input.blocked == null -> StepState(StepId.BLOCKS, SourcesHealth.CHECKING, "No se pudo consultar (¿tu DNS filtra hayahora.futbol?)")
        input.blocked.isEmpty() -> StepState(StepId.BLOCKS, SourcesHealth.OK, "Sin bloqueo en tus fuentes activas")
        input.rescued >= input.blocked.size -> StepState(StepId.BLOCKS, SourcesHealth.PARTIAL, "${input.blocked.size} bloqueadas por LaLiga · todas responden por otro camino")
        input.measured < input.blocked.size -> StepState(StepId.BLOCKS, SourcesHealth.PARTIAL, "${input.blocked.size} bloqueadas por LaLiga · pulsa para comprobarlas y arreglar")
        else -> StepState(StepId.BLOCKS, SourcesHealth.DOWN, "${input.blocked.size - input.rescued} de ${input.blocked.size} bloqueadas sin respuesta")
    }

    val cloudflare = when {
        !online -> waiting(StepId.CLOUDFLARE, "Esperando a la conexión")
        clockBad -> waiting(StepId.CLOUDFLARE, "Esperando a que la hora sea correcta")
        else -> bypassSummary(input.bypass, now).let { (health, text) -> StepState(StepId.CLOUDFLARE, health, text) }
    }

    val warp = warpSummary(input.warp).let { (health, text) -> StepState(StepId.WARP, health, text) }
    return listOf(clock, network, dns, blocks, cloudflare, warp)
}

/** El primer paso que falla de verdad (rojo o sin conexión); un aviso o un paso en espera no cuenta. Null si todo va. */
internal fun firstFailing(steps: List<StepState>): StepState? = steps.firstOrNull { it.health == SourcesHealth.DOWN || it.health == SourcesHealth.OFFLINE }

/** Lo que ve el usuario: una línea de estado y, solo si algo falla o avisa, los pasos con su frase en lenguaje llano. Los pasos que van bien o esperan no salen. */
internal data class ChainSummary(val headline: String, val problems: List<Pair<StepState, String>>) {
    val hasProblems get() = problems.isNotEmpty()
}

/**
 * Del detalle de [buildSteps] al resumen: «Conexión correcta · Ethernet», «Conexión funcionando, con avisos» (algo se rodea o se filtra, pero responde) o «Hay un
 * problema con la conexión». La hora y el DNS no los arregla la app: se dicen y, si hay forma, cómo.
 */
internal fun summarize(steps: List<StepState>, transport: String?): ChainSummary {
    val problems = steps.filter { it.health == SourcesHealth.DOWN || it.health == SourcesHealth.OFFLINE || it.health == SourcesHealth.PARTIAL }
        .map { it to plainLine(it) }
    val failing = steps.any { it.health == SourcesHealth.DOWN || it.health == SourcesHealth.OFFLINE }
    val headline = when {
        failing -> "Hay un problema con la conexión"
        problems.isNotEmpty() -> "Conexión funcionando, con avisos"
        else -> listOfNotNull("Conexión correcta", transport).joinToString(" · ")
    }
    return ChainSummary(headline, problems)
}

/** La frase de un paso con problema: su nombre y su estado sin la invitación a pulsar (ya no hay una tarjeta por paso), y cómo arreglar lo que solo se arregla fuera. */
private fun plainLine(step: StepState): String {
    val name = step.id.title.substringAfter(" · ")
    val body = step.text.substringBefore(" · pulsa").trim()
    return when (step.id) {
        StepId.CLOCK -> "$name: ${body.replaceFirstChar { it.lowercase() }}. Ajústala en Ajustes de Android › Fecha y hora"
        else -> "$name: $body"
    }
}
