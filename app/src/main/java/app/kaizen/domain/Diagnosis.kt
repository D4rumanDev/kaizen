package app.kaizen.domain

import app.kaizen.domain.ConnectionStats.Total

/** De quién es un fallo y con qué cifras se dice: [evidence] enseña la historia del servidor y de la fuente. */
data class Diagnosis(val origin: Origin, val evidence: String)

/**
 * De quién es un fallo de [cause]: el origen habitual de la causa, corregido con la historia. Si la causa apunta a la red o a la fuente pero [server] falla mucho
 * ([BAD_RATE] o más con [MIN_SAMPLE] intentos), el culpable es ese servidor; si casi nunca falla, se dice que apunta a tu red o a la TV. [link] son los enlaces
 * de la fuente que lo ofreció.
 */
fun ConnectionStats.diagnose(cause: Cause, server: Total?, link: Total?): Diagnosis {
    // Solo se juzga a un servidor con intentos suficientes.
    val serverRate = server?.takeIf { it.total >= MIN_SAMPLE }?.failRate
    val serverBad = serverRate != null && serverRate >= BAD_RATE
    val serverGood = serverRate != null && serverRate < GOOD_RATE
    val origin = if ((cause.origin == Origin.NETWORK || cause.origin == Origin.SOURCE) && serverBad) Origin.SERVER else cause.origin
    val parts = buildList {
        server?.let { add("servidor ${it.name}: falla ${percent(it)} (${it.fail} de ${it.total})") }
        link?.let { add("enlaces de ${it.name}: fallan ${percent(it)} (${it.fail} de ${it.total})") }
        if (serverGood && cause.origin == Origin.NETWORK) add("el servidor funciona en otros intentos: apunta a tu red o a la TV")
        if (serverBad && origin != cause.origin) add("el servidor falla con frecuencia: probablemente es suyo")
    }
    return Diagnosis(origin, parts.joinToString(" · ").ifEmpty { "sin historia suficiente" })
}

private fun percent(total: Total) = "${Math.round(total.failRate * 100)} %"

private const val BAD_RATE = 0.3f
private const val GOOD_RATE = 0.1f
