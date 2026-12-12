@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.kaizen.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.kaizen.bypass.BypassStatus
import app.kaizen.commons.ClockCheck
import app.kaizen.commons.DnsCheck
import app.kaizen.commons.HostGate
import app.kaizen.commons.KaizenProgress
import app.kaizen.commons.KaizenSettings
import app.kaizen.commons.LaLigaBlock
import app.kaizen.commons.NetworkState
import app.kaizen.commons.warp.WarpTunnel
import app.kaizen.domain.Library
import app.kaizen.source.AnimeSources
import app.kaizen.source.SourceChallenge
import app.kaizen.tv.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlin.time.Duration.Companion.seconds

/** Una señal sobre el icono de una entrada del menú: [symbol] (vacío = solo el punto), [color] de fondo, [line] con la causa y [contentColor] legible sobre [color]. */
internal data class MenuBadge(val symbol: String, val color: Color, val line: String, val contentColor: Color = Color.Black)

/** Lo que se sabe de la conexión sin medir nada nuevo. */
internal data class SourcesSignals(
    val offline: Boolean = false,
    val clockWrong: Boolean = false,
    val cloudflareFails: Boolean = false,
    val needsVerification: Boolean = false,
    val laLiga: Boolean = false,
    val dnsFails: Boolean = false,
    val selected: Int = 1,
    val down: Int = 0,
    /** Con fallos recientes pero sin pausa. */
    val failing: Int = 0,
    val warpUp: Boolean = false
)

/** El badge de «Fuentes»: solo la causa más grave, en este orden; null si todo va bien. WARP activo es información, no un fallo. */
internal fun sourcesBadge(s: SourcesSignals): MenuBadge? {
    val bad = s.down + s.failing
    return when {
        s.offline -> MenuBadge("⌀", StatusOffline, "Sin Internet")
        s.clockWrong -> MenuBadge("!", StatusDown, "Hora incorrecta")
        s.cloudflareFails -> MenuBadge("!", StatusDown, "Cloudflare falla")
        s.selected > 0 && s.down >= s.selected -> MenuBadge("!", StatusDown, "Todas en pausa")
        s.needsVerification -> MenuBadge("?", StatusWarn, "Pide verificación")
        s.laLiga -> MenuBadge("!", StatusWarn, "Bloqueo LaLiga")
        s.dnsFails -> MenuBadge("!", StatusWarn, "Falla el DNS")
        bad > 0 -> MenuBadge("$bad", StatusWarn, if (bad == 1) "1 fuente falla" else "$bad fuentes fallan")
        s.warpUp -> MenuBadge("W", Accent, "WARP activo", contentColor = Color.White)
        else -> null
    }
}

/** El túnel, la hora y la caducidad de los fallos no avisan de sus cambios: se releen cada tanto mientras el menú está a la vista. */
private val BADGE_REFRESH = 15.seconds

private fun readSignals(): SourcesSignals {
    val selected = AnimeSources.selected
    val hosts = selected.map { it.host }
    val bypass = BypassStatus.snapshot.value
    val clock = ClockCheck.status().state
    return SourcesSignals(
        offline = NetworkState.isOffline,
        clockWrong = clock == ClockCheck.State.SKEWED || clock == ClockCheck.State.CERTIFICATE,
        cloudflareFails = bypass.pausedUntil > System.currentTimeMillis() || bypass.state == BypassStatus.State.FAILED || bypass.state == BypassStatus.State.UNREACHABLE,
        needsVerification = SourceChallenge.pending.value.any { it in hosts },
        laLiga = LaLigaBlock.failedRecently(),
        dnsFails = DnsCheck.recentlyFailing(hosts),
        selected = selected.size,
        down = selected.count { HostGate.isDown(it.host) },
        failing = selected.count { !HostGate.isDown(it.host) && HostGate.recentFailure(it.host) != null },
        warpUp = WarpTunnel.isUp()
    )
}

@Composable
internal fun rememberSourcesBadge(): MenuBadge? {
    val badge by remember {
        val ticks = flow { while (true) { emit(Unit); delay(BADGE_REFRESH) } }
        merge(ticks, KaizenSettings.sourceIdsFlow, HostGate.down, HostGate.failureVersion, NetworkState.mode, BypassStatus.snapshot, SourceChallenge.pending)
            .map { sourcesBadge(readSignals()) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
    }.collectAsStateWithLifecycle(null)
    return badge
}

/** Punto en «Vistos» cuando «Seguir viendo» tiene algo (la misma cuenta que esa fila: capítulos del historial en curso). */
@Composable
internal fun rememberContinueBadge(): MenuBadge? {
    val pending by remember {
        combine(Library.history, KaizenProgress.changes) { history, _ ->
            val started = KaizenProgress.inProgress()
            started.isNotEmpty() && history.any { it.progressKey() in started }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }.collectAsStateWithLifecycle(false)
    return if (pending) MenuBadge("", StatusDown, "Para seguir viendo") else null
}

/** El icono de una entrada del menú con su [badge] en la esquina. */
@Composable
internal fun MenuIcon(icon: Int, badge: MenuBadge?) {
    Box(Modifier.size(IconSm)) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(IconSm))
        if (badge != null) {
            val dot = badge.symbol.isEmpty()
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-4).dp).size(if (dot) 9.dp else 13.dp)
                    .clip(CircleShape).background(badge.color).semantics { contentDescription = badge.line },
                contentAlignment = Alignment.Center
            ) {
                if (!dot) Text(badge.symbol, color = badge.contentColor, fontSize = 9.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
