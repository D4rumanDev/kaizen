package app.kaizen.tv.ui

import app.kaizen.tv.ui.theme.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.commons.runCatchingCoop
import app.kaizen.domain.WatchInsights
import app.kaizen.tv.ui.stats.ActivityTab
import app.kaizen.tv.ui.stats.ConnectionTab
import app.kaizen.tv.ui.stats.QualityTab
import app.kaizen.tv.ui.stats.loadInsights
import app.kaizen.tv.ui.stats.loadStats

/**
 * «Estadísticas» (Configuración), en tres pestañas: **Tu actividad** (lo que ves: tus estilos, estudios, épocas, formatos y ritmo) y **Conexión** (cómo van las fuentes
 * y los servidores: fallos por día y por día de la semana, y cuáles fallan más) y **Calidad** (cómo se ve cada fuente y servidor). Los estilos tardan la primera vez: se piden a las fichas de tus series.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun StatsPage() {
    var tab by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    // Se calcula una vez y no al cambiar de pestaña (que se cambia al enfocar): recorre todo el historial y consulta una ficha por serie.
    val stats = rememberLoadable { loadStats() }
    val insights = rememberLoadable { runCatchingCoop { loadInsights() }.getOrNull() ?: WatchInsights.compute(emptyList()) }.valueOrNull
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("Tu actividad", "Conexión", "Calidad").forEachIndexed { index, title -> StatsTab(title, selected = tab == index, if (index == 0) Modifier.focusRequester(first) else Modifier) { tab = index } }
        }
        when (tab) {
            0 -> ActivityTab(stats, insights)
            1 -> ConnectionTab()
            else -> QualityTab()
        }
    }
}

/** Una pestaña: al enfocarla (o pulsarla) se muestra; la elegida va en el color de acento. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun StatsTab(title: String, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        title, color = Color.White, fontSize = Text16, fontWeight = FontWeight.Medium,
        modifier = modifier
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onSelect() }
            .clip(ShapePill)
            .background(if (selected) Accent else White10)
            .then(if (focused) Modifier.border(BorderStroke(2.dp, White60), ShapePill) else Modifier)
            .clickable { onSelect() }
            .padding(horizontal = 20.dp, vertical = 8.dp)
    )
}
