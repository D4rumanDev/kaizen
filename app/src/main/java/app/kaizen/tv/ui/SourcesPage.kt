@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.kaizen.tv.ui

import app.kaizen.tv.ui.theme.*

import app.kaizen.commons.logError
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import app.kaizen.R
import app.kaizen.bypass.BypassStatus
import app.kaizen.bypass.launchBypass
import app.kaizen.commons.findActivity
import app.kaizen.commons.AppScope
import app.kaizen.commons.ClockCheck
import app.kaizen.commons.DnsCheck
import app.kaizen.commons.runCatchingCoop
import app.kaizen.tv.ui.components.FocusCard
import kotlin.time.Duration.Companion.milliseconds
import app.kaizen.commons.ConnectionDoctor
import app.kaizen.commons.HostGate
import app.kaizen.commons.NetworkState
import app.kaizen.commons.LaLigaBlock
import app.kaizen.commons.warp.WarpMode
import app.kaizen.commons.warp.WarpTunnel
import app.kaizen.tv.ui.components.SectionTitle
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds
import app.kaizen.tv.settings.setSourceActive
import app.kaizen.commons.KaizenSettings
import app.kaizen.source.AnimeSource
import app.kaizen.source.AnimeSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Estado de las fuentes marcadas: todas responden, alguna en pausa o todas en pausa. */
enum class SourcesHealth(val color: Color, val label: String) {
    OK(StatusOk, "Todas responden"),
    PARTIAL(StatusWarn, "Alguna con fallos o en pausa"),
    DOWN(StatusDown, "Todas en pausa"),
    /** Aún sin medir (solo en la tarjeta de una fuente): círculo vacío, ni bueno ni malo. */
    CHECKING(Color.Gray, "Midiendo"),
    /** Sin Internet (detectado o modo sin conexión): no es culpa de las fuentes, que ni se consultan. Icono de wifi tachado. */
    OFFLINE(Color(0xFF8AB4F8), "Sin Internet"),
    /** Un paso de la ruta que espera a otro anterior que falla: no se mide hasta entonces. Guion gris, para no confundirlo con «midiendo». */
    WAITING(Color.Gray, "Esperando");

    companion object {
        fun current(): SourcesHealth {
            if (NetworkState.isOffline) return OFFLINE
            val selected = AnimeSources.selected
            val down = selected.count { HostGate.isDown(it.host) }
            val failing = selected.count { !HostGate.isDown(it.host) && HostGate.recentFailure(it.host) != null }
            return when {
                down == 0 && failing == 0 -> OK
                down == selected.size -> DOWN
                else -> PARTIAL
            }
        }
    }
}

/** Piloto de estado: color y forma (círculo, triángulo, cuadrado) de [health], para no depender solo del color. */
@Composable
internal fun Led(health: SourcesHealth, size: androidx.compose.ui.unit.Dp = 24.dp, description: String? = null) {
    Canvas(Modifier.size(size).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val radius = this.size.minDimension / 2.5f
        val middle = center
        when (health) {
            SourcesHealth.OK -> drawCircle(health.color, radius = radius)
            SourcesHealth.PARTIAL -> drawPath(Path().apply {
                moveTo(middle.x, middle.y - radius)
                lineTo(middle.x + radius, middle.y + radius)
                lineTo(middle.x - radius, middle.y + radius)
                close()
            }, health.color)
            SourcesHealth.CHECKING -> drawCircle(health.color, radius = radius, style = androidx.compose.ui.graphics.drawscope.Stroke(width = radius / 3f))
            SourcesHealth.DOWN -> drawRect(health.color, topLeft = Offset(middle.x - radius, middle.y - radius), size = Size(radius * 2, radius * 2))
            SourcesHealth.WAITING -> drawLine(health.color, Offset(middle.x - radius, middle.y), Offset(middle.x + radius, middle.y), strokeWidth = radius / 2.5f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            // Wifi tachado: punto, dos arcos y una raya en diagonal (forma propia: no depende solo del color).
            SourcesHealth.OFFLINE -> {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = radius / 3.2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                val base = Offset(middle.x, middle.y + radius * 0.75f)
                drawCircle(health.color, radius = radius / 5f, center = base)
                listOf(0.7f, 1.35f).forEach { reach ->
                    val r = radius * reach
                    drawArc(health.color, startAngle = -135f, sweepAngle = 90f, useCenter = false, topLeft = Offset(base.x - r, base.y - r), size = Size(r * 2, r * 2), style = stroke)
                }
                drawLine(Color.White, Offset(middle.x - radius, middle.y - radius), Offset(middle.x + radius, middle.y + radius), strokeWidth = radius / 3.2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

/**
 * Logo de [source]: el icono de su propia web (apple-touch-icon o favicon), con el piloto de estado en una esquina.
 * Si no hay icono o no carga, la inicial de su nombre.
 */
@Composable
internal fun SourceLogo(source: AnimeSource, health: SourcesHealth, size: Dp = 56.dp, disabled: Boolean = false) {
    // Los iconos que declara la propia portada (se piden una vez y se guardan); mientras no hay ninguno, las rutas de siempre.
    var declared by remember(source.host) { mutableStateOf(app.kaizen.source.SourceIcons.saved(source.host)) }
    LaunchedEffect(source.host) { declared = app.kaizen.source.SourceIcons.refresh(source.host) }
    val urls = remember(source.host, declared) { declared.ifEmpty { listOf("https://${source.host}/apple-touch-icon.png", "https://${source.host}/favicon.ico") } }
    LogoBadge(urls, health, size, disabled = disabled) {
        Text(source.name.take(1).uppercase(), color = if (disabled) Color.Gray else Color.White, fontSize = (size.value / 2).sp, fontWeight = FontWeight.Bold)
    }
}

/** Logo de Cloudflare para la tarjeta del bypass: el de su web y, si no carga, una nube naranja dibujada. */
@Composable
internal fun CloudflareLogo(health: SourcesHealth, size: Dp = 56.dp) {
    val urls = remember { listOf("https://www.cloudflare.com/apple-touch-icon.png", "https://www.cloudflare.com/favicon.ico") }
    LogoBadge(urls, health, size) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val orange = CloudflareOrange
            val w = this.size.width
            val h = this.size.height
            drawCircle(orange, radius = h * 0.26f, center = Offset(w * 0.32f, h * 0.58f))
            drawCircle(orange, radius = h * 0.34f, center = Offset(w * 0.58f, h * 0.44f))
            drawRoundRect(orange, topLeft = Offset(w * 0.04f, h * 0.52f), size = Size(w * 0.92f, h * 0.3f), cornerRadius = CornerRadius(h * 0.15f))
        }
    }
}

/** Cuadro con la imagen de la primera de [urls] que cargue, o [fallback] si ninguna, y el piloto de [health] en una esquina. */
@Composable
/** Con [disabled] el logo va en grises y en la esquina, en vez del piloto, una cruz. */
private fun LogoBadge(urls: List<String>, health: SourcesHealth, size: Dp, disabled: Boolean = false, fallback: @Composable () -> Unit) {
    var attempt by remember(urls) { mutableIntStateOf(0) }
    var failed by remember(urls) { mutableStateOf(false) }
    Box(Modifier.size(size)) {
        Box(Modifier.matchParentSize().clip(ShapeLg).background(SurfaceMuted), contentAlignment = Alignment.Center) {
            if (failed) fallback()
            else AsyncImage(
                model = urls[attempt],
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = if (disabled) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
                alpha = if (disabled) 0.5f else 1f,
                onError = { if (attempt < urls.lastIndex) attempt++ else failed = true },
                modifier = Modifier.matchParentSize().padding(4.dp)
            )
        }
        if (disabled) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(Color.DarkGray), contentAlignment = Alignment.Center) {
            Text("✖", color = Color.LightGray, fontSize = 12.sp)
        }
        else Box(Modifier.align(Alignment.BottomEnd)) { Led(health, 22.dp) }
    }
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

/**
 * «Fuentes» del menú lateral: estado de cada fuente marcada. Una fuente en pausa (no responde) no se usa, como si
 * no estuviera marcada, hasta que acaba la pausa (2, 5, 10 min y luego 1 h si sigue sin responder) o se comprueba
 * aquí y responde.
 */
@Composable
internal fun SourcesPage() {
    // Se recompone al cambiar las fuentes marcadas o las pausas.
    val changes by remember { KaizenSettings.sourceIdsFlow.combine(HostGate.down) { ids, down -> ids to down }.combine(HostGate.failureVersion) { pair, failures -> pair to failures } }
        .collectAsStateWithLifecycle(initialValue = null)
    /** Última comprobación por fuente. */
    val lastCheck = remember { mutableStateMapOf<String, HostGate.CheckResult>() }
    val bypass by BypassStatus.snapshot.collectAsStateWithLifecycle()
    // El estado de la red se ve al instante: sin esperar a ninguna medición.
    val network by NetworkState.mode.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Los datos de cada paso de la ruta (ver [buildSteps]): se leen fuera del hilo principal al abrir y cada pocos segundos.
    var blocked by remember { mutableStateOf<Set<String>?>(null) }
    var warp by remember { mutableStateOf<WarpTunnel.Snapshot?>(null) }
    var watching by remember { mutableStateOf(LaLigaBlock.isWatching()) }
    var transport by remember { mutableStateOf<String?>(null) }
    var clockStatus by remember { mutableStateOf(ClockCheck.Status(ClockCheck.State.UNKNOWN)) }
    var dnsFailing by remember { mutableStateOf<List<String>?>(null) }
    /** El paso que se está comprobando ahora (null si ninguno): mientras tanto otra pulsación se ignora. */
    var running by remember { mutableStateOf<StepId?>(null) }
    var ranAll by remember { mutableStateOf(false) }
    // Mientras dura la primera medición de las fuentes las tarjetas no ponen texto, solo el círculo vacío (antes ponían «Activa» y a los segundos cambiaban).
    var probing by remember { mutableStateOf(true) }

    // Los bloqueos y la reparación miran las fuentes activas (las que el usuario usa): una desactivada y bloqueada no debe parar la ruta ni salir en rojo.
    suspend fun readBlocked(force: Boolean = false) { blocked = runCatchingCoop { LaLigaBlock.blockedHostsOrNull(AnimeSources.selected.map { it.host }, force) }.getOrNull() }
    suspend fun readWarp() { warp = withContext(Dispatchers.IO) { runCatching { WarpTunnel.snapshot(context) }.getOrNull() } }
    /** Reintentar la red: borra las pruebas de «sin Internet» y hace una sonda real, para que el estado salga de lo que responde y no solo de borrar. */
    suspend fun retryNetwork() {
        NetworkState.retry()
        AnimeSources.selected.firstOrNull()?.let { source -> withContext(Dispatchers.IO) { runCatchingCoop { HostGate.probe("https://${source.host}/") } } }
    }
    suspend fun checkDns() { dnsFailing = withContext(Dispatchers.IO) { DnsCheck.failing(AnimeSources.selected.map { it.host }) } }

    /** «Arreglar conexión»: enciende el desvío de IP, relee los bloqueos, comprueba todas las fuentes y, si alguna sigue bloqueada, prepara el túnel. */
    suspend fun repair() {
        val report = ConnectionDoctor.repair(AnimeSources.selected.map { it.host })
        AnimeSources.selected.forEach { source -> report.results[source.host]?.let { lastCheck[source.id] = it } }
        readBlocked(); readWarp()
        KaizenToast.toastLong(report.summary())
    }

    LaunchedEffect(Unit) { readBlocked() }
    LaunchedEffect(Unit) {
        while (true) {
            readWarp()
            watching = LaLigaBlock.isWatching()
            transport = withContext(Dispatchers.IO) { NetworkState.transportLabel() }
            clockStatus = ClockCheck.status()
            delay(WARP_REFRESH)
        }
    }
    // Sin conexión no se mide nada; al volver la red se mide (la clave cambia y se relanza).
    LaunchedEffect(network == NetworkState.Mode.ONLINE) {
        if (network != NetworkState.Mode.ONLINE) { probing = false; return@LaunchedEffect }
        probing = true
        try {
            val results = withContext(Dispatchers.IO) {
                coroutineScope { AnimeSources.selected.map { source -> async { source to HostGate.probe("https://${source.host}/") } }.awaitAll() }
            }
            results.forEach { (source, result) -> if (lastCheck[source.id] == null) lastCheck[source.id] = result }
        } finally {
            probing = false
        }
        checkDns()
    }

    /** Pulsar la tarjeta de un paso: comprueba ese paso y, si falla, lo arregla (lo que se pueda arreglar desde aquí). En AppScope: salir de la pantalla a mitad no corta nada. */
    fun act(step: StepState) {
        if (running != null) return
        running = step.id
        AppScope.launch {
            try {
                when (step.action) {
                    StepAction.OPEN_DATE_SETTINGS -> {
                        // Si la hora estaba mal se abren los ajustes y se olvidan las medidas viejas: al volver, el paso se mide de nuevo con respuestas nuevas.
                        val wasBad = ClockCheck.status().state.let { it == ClockCheck.State.SKEWED || it == ClockCheck.State.CERTIFICATE }
                        if (wasBad) { openDateSettings(context); ClockCheck.forget() }
                        clockStatus = ClockCheck.status()
                    }
                    StepAction.RETRY_NETWORK -> retryNetwork()
                    StepAction.CHECK_DNS -> checkDns()
                    StepAction.REPAIR_BLOCKS -> repair()
                    StepAction.BYPASS -> context.findActivity()?.launchBypass(app.kaizen.tv.ui.TVMain.BYPASS_REQUEST, force = true)
                    StepAction.CYCLE_WARP -> {
                        runCatchingCoop { WarpTunnel.setMode(context, WarpMode.of(KaizenSettings.warpMode).next()) }.onSuccess { it?.let(KaizenToast::toastLong) }.onFailure(::logError)
                        readWarp()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(e)
            } finally {
                running = null
            }
        }
    }

    /** «Comprobar y solucionar todo»: recorre los pasos en orden y se para en el primero que falla de verdad (la banda dice cuál y por qué). */
    fun runAll() {
        if (running != null) return
        // Antes de lanzar la corrutina, como en act(): dos pulsaciones seguidas no arrancan dos recorridos.
        running = StepId.CLOCK
        ranAll = true
        AppScope.launch {
            try {
                // Lo medido antes de arreglar la hora ya no vale: se vuelve a medir con las respuestas de este recorrido.
                if (ClockCheck.status().state == ClockCheck.State.SKEWED) ClockCheck.forget()
                clockStatus = ClockCheck.status(); delay(STEP_PAUSE)
                if (clockStatus.state == ClockCheck.State.SKEWED || clockStatus.state == ClockCheck.State.CERTIFICATE) return@launch
                running = StepId.NETWORK
                if (NetworkState.mode.value != NetworkState.Mode.ONLINE) { retryNetwork(); delay(STEP_PAUSE) }
                if (NetworkState.mode.value != NetworkState.Mode.ONLINE) return@launch
                running = StepId.DNS; checkDns(); delay(STEP_PAUSE)
                running = StepId.BLOCKS; repair()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(e)
            } finally {
                running = null
            }
        }
    }

    CardGrid {
        // Leer el valor aquí suscribe la rejilla: se rehace al cambiar las fuentes marcadas o las pausas.
        changes
        val selected = AnimeSources.selected
        val all = AnimeSources.all
        val blockedSources = selected.filter { blocked != null && it.host in blocked.orEmpty() }
        // Un paso que se está comprobando ahora sale como «midiendo», con su texto.
        val steps = buildSteps(
            ChainInput(clockStatus, network, transport, dnsFailing, blocked, watching, blockedSources.count { lastCheck[it.id]?.ok == true }, blockedSources.count { lastCheck[it.id] != null }, bypass, warp)
        ).map { if (it.id == running) it.copy(health = SourcesHealth.CHECKING, text = "Comprobando…") else it }

        // La ruta de la conexión, en el orden del diagrama: el primer paso que no está en verde es el problema. Una tarjeta, una acción.
        fullWidth { SectionTitle("Ruta de la conexión", trailing = { ChainButton(running != null, ::runAll) }) }
        fullWidth {
            val line = when {
                running != null -> "Comprobando paso a paso…"
                ranAll -> chainBanner(steps, selected.count { lastCheck[it.id]?.ok == true }, selected.size)
                else -> "Pulsa un paso para comprobarlo y solucionarlo, o «Comprobar y solucionar todo»"
            }
            Text(line, color = White70, fontSize = Text14, modifier = Modifier.padding(bottom = 4.dp))
        }
        items(steps.size, key = { steps[it].id }, contentType = { "step" }) { index ->
            val step = steps[index]
            IconTextCard(step.id.title, { act(step) }, summary = step.text) { NetworkBadge(step.health, size = 40.dp) }
        }
        // Todas las fuentes. Pulsar una la activa o la desactiva (como en los botones del reproductor); siempre queda al menos una.
        fullWidth { SectionTitle("Fuentes") }
        items(all.size, key = { all[it].id }, contentType = { "source" }) { index ->
            val source = all[index]
            val active = source in selected
            val pausedUntil = HostGate.downUntil(source.host)
            val result = lastCheck[source.id]
            val failure = HostGate.recentFailure(source.host)
            val state = sourceState(active, pausedUntil, result, failure, probing, { timeFormat.format(Date(it)) }, blocked.orEmpty().contains(source.host), network, ConnectionDoctor.routeOf(source.host, warp?.up == true))
            IconTextCard(if (state.text.isEmpty()) source.name else "${source.name}\n${state.text}", { setSourceActive(source.id, !active) },
                background = if (active) ActiveCard else InactiveCard, contentColor = if (active) Color.White else InactiveContent) {
                SourceLogo(source, size = 40.dp, disabled = !active, health = state.health)
            }
        }
    }
}

/** El botón de «Comprobar y solucionar todo», junto al título de la ruta. */
@Composable
private fun ChainButton(busy: Boolean, onClick: () -> Unit) {
    FocusCard(Modifier.size(360.dp, 48.dp), onClick) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (busy) "Comprobando…" else "⟳  Comprobar y solucionar todo", color = Color.White, fontSize = Text16, fontWeight = FontWeight.Bold)
        }
    }
}

/** Abre los ajustes de fecha y hora de Android; si esta tele no los ofrece, dice por dónde se llega. */
private fun openDateSettings(context: android.content.Context) {
    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_DATE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { KaizenToast.toastLong("Ajustes de Android › Preferencias del dispositivo › Fecha y hora") }
}

/** Pausa corta entre pasos de «Comprobar y solucionar todo»: da tiempo a ver cada paso en «comprobando». */
private val STEP_PAUSE = 400.milliseconds

/** Cada cuánto se vuelve a leer el estado del túnel WARP mientras «Fuentes» está abierta. */
private val WARP_REFRESH = 5.seconds

/**
 * Color y texto de la tarjeta de WARP: activo si el túnel está subido; apagado, en espera (solo con bloqueo de LaLiga) o con lo que falta para subirlo.
 * Null: aún no se ha leído.
 */
internal fun warpSummary(s: WarpTunnel.Snapshot?): Pair<SourcesHealth, String> = when {
    s == null -> SourcesHealth.CHECKING to "Comprobando…"
    s.up -> SourcesHealth.OK to "Túnel activo · ${s.mode.label} · pulsa para cambiar de modo"
    s.mode == WarpMode.OFF -> SourcesHealth.CHECKING to "Apagado · pulsa para cambiar de modo"
    s.mode == WarpMode.ON_BLOCK && !s.consent -> SourcesHealth.PARTIAL to "En espera, pero falta el permiso de VPN · pulsa para cambiar de modo"
    s.mode == WarpMode.ON_BLOCK -> SourcesHealth.OK to "En espera · se activa si LaLiga bloquea · pulsa para cambiar de modo"
    !s.consent -> SourcesHealth.DOWN to "Siempre, pero falta el permiso de VPN"
    !s.account -> SourcesHealth.PARTIAL to "Siempre, sin cuenta registrada · pulsa para cambiar de modo"
    else -> SourcesHealth.DOWN to "Siempre, pero el túnel está bajado · pulsa para cambiar de modo"
}

/**
 * Color y texto de la tarjeta de LaLiga: [blocked] son las fuentes activas con la IP bloqueada hoy; null si no se pudo saber. [watching] dice si el aviso está encendido
 * (sin él no se consulta nada). [active] es cuántas fuentes están activas.
 */
internal fun laLigaSummary(watching: Boolean, blocked: Set<String>?, active: Int): Pair<SourcesHealth, String> = when {
    !watching -> SourcesHealth.CHECKING to "Aviso apagado"
    blocked == null -> SourcesHealth.CHECKING to "No se pudo consultar (¿hayahora.futbol filtrado por tu DNS?)"
    blocked.isEmpty() -> SourcesHealth.OK to "Sin bloqueo"
    else -> SourcesHealth.DOWN to "${blocked.size} de $active fuentes bloqueadas"
}

/** Estado y texto de la tarjeta «Red» de «Fuentes», que es solo un indicador: con conexión, círculo verde; sin ella, el motivo. */
internal fun networkSummary(mode: NetworkState.Mode, transport: String? = null, clock: ClockCheck.Status = ClockCheck.Status(ClockCheck.State.UNKNOWN)): Pair<SourcesHealth, String> = when (mode) {
    // Con conexión se dice cómo (Wi-Fi o Ethernet) y si la hora es de fiar: con la hora mal los certificados fallan y parece que caen todas las fuentes.
    NetworkState.Mode.ONLINE -> (if (clock.state == ClockCheck.State.SKEWED || clock.state == ClockCheck.State.CERTIFICATE) SourcesHealth.PARTIAL else SourcesHealth.OK) to
        listOfNotNull("Con conexión", transport, ClockCheck.describe(clock).takeIf { it.isNotEmpty() }).joinToString(" · ")
    NetworkState.Mode.NO_INTERNET -> SourcesHealth.OFFLINE to "Sin Internet (detectado)"
    NetworkState.Mode.OFFLINE_MANUAL -> SourcesHealth.OFFLINE to "Modo sin conexión (se cambia en Configuración › Datos y caché)"
}

/** El piloto de la red a tamaño de logo: un cuadro con el piloto grande en el centro. */
@Composable
internal fun NetworkBadge(health: SourcesHealth, size: Dp = 56.dp) {
    Box(Modifier.size(size).clip(ShapeLg).background(SurfaceMuted), contentAlignment = Alignment.Center) { Led(health, size * 0.7f) }
}

/** Color y texto del estado del bypass de Cloudflare para su tarjeta de «Fuentes». */
internal fun bypassSummary(b: BypassStatus.Snapshot, now: Long = System.currentTimeMillis()): Pair<SourcesHealth, String> {
    val at = if (b.at > 0) " · ${timeFormat.format(Date(b.at))}" else ""
    val took = if (b.millis > 0) " · ${b.millis} ms" else ""
    if (b.pausedUntil > now) return SourcesHealth.DOWN to "En pausa hasta ${timeFormat.format(Date(b.pausedUntil))}"
    return when (b.state) {
        BypassStatus.State.UNKNOWN -> SourcesHealth.OK to "Sin lanzar · pulsa para probar"
        BypassStatus.State.RUNNING -> SourcesHealth.PARTIAL to "En marcha…"
        BypassStatus.State.OK -> SourcesHealth.OK to "Activo$at$took"
        BypassStatus.State.NOT_NEEDED -> SourcesHealth.OK to "No hace falta$at$took"
        BypassStatus.State.FAILED -> SourcesHealth.DOWN to "Falló$at$took"
        BypassStatus.State.UNREACHABLE -> SourcesHealth.DOWN to "Cloudflare no responde$at"
    }
}
