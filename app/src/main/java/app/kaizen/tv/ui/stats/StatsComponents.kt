@file:OptIn(ExperimentalLayoutApi::class)

package app.kaizen.tv.ui.stats

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import app.kaizen.R
import app.kaizen.commons.appString
import app.kaizen.tv.ui.theme.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.tv.ui.*

private val TileColor = SurfaceCard
private val BarTrack = White20

/** La lectura de las estadísticas falló: se dice y se anota (antes la excepción tiraba la pantalla). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun StatsFailed(error: Throwable) {
    LaunchedEffect(error) { app.kaizen.commons.logError(error) }
    Column(Modifier.fillMaxSize().padding(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp)) {
        Text(appString(R.string.ui_estadisticas_no_calculadas), color = White80, fontSize = Text15)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun StatsLoading() {
    Column(Modifier.fillMaxSize().padding(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(appString(R.string.ui_calculando_estadisticas), color = White80, fontSize = Text15)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(STATS_PLACEHOLDERS) { Box(Modifier.width(190.dp).height(72.dp).clip(ShapeMd).background(TileColor.copy(alpha = 0.5f))) }
        }
    }
}

private const val STATS_PLACEHOLDERS = 4

/** La lista vertical de una pestaña de estadísticas: mismos márgenes y separación en todas. */
@Composable
internal fun StatsList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

/** Una pestaña que se calcula aparte: «calculando…» mientras carga, el aviso si falla y [content] con el resultado. */
@Composable
internal fun <T> StatsLoaded(state: Loadable<T>, content: @Composable (T) -> Unit) {
    when (state) {
        Loadable.Loading -> StatsLoading()
        is Loadable.Failed -> StatsFailed(state.error)
        is Loadable.Ready -> content(state.value)
    }
}

/** Filas por clasificación: un bloque se enfoca entero, así que uno más alto que la pantalla dejaría filas sin ver. */
internal const val RANKED_SHOWN = 8

/** Bloque enfocable (así el mando puede bajar por la página) con su título. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun Block(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(BorderStroke(2.dp, White60), RoundedCornerShape(6.dp)) else Modifier)
            .clip(RoundedCornerShape(6.dp))
            .focusable()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = Color.White, fontSize = Text18, fontWeight = FontWeight.Bold)
        content()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun Note(text: String) = Text(text, color = White80, fontSize = Text15)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun Tile(value: String, label: String, modifier: Modifier = Modifier) {
    // Todas con la misma altura (un texto largo en dos líneas hacía una más alta que las demás): el texto va en una sola línea.
    Column(modifier.height(TILE_HEIGHT).clip(ShapeMd).background(TileColor).padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
        Text(value, color = Color.White, fontSize = Text24, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = White70, fontSize = Text15, maxLines = 1)
    }
}

/** Una barra llena en [fraction] (0 a 1) con su texto a la derecha. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun Bar(label: String, fraction: Float, valueText: String, color: Color = Accent, valueWidth: Dp = 90.dp, labelWidth: Dp = 190.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = Color.White, fontSize = Text15, maxLines = 1, modifier = Modifier.width(labelWidth))
        Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(BarTrack)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
        }
        Text(valueText, color = White80, fontSize = Text14, modifier = Modifier.width(valueWidth))
    }
}

private val TILE_HEIGHT = 80.dp
