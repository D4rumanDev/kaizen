@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.kaizen.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.tv.ui.theme.*

/** El fondo y el borde de los paneles. */
internal fun Modifier.panelSurface(): Modifier = clip(ShapeMd).background(SurfaceCard).border(1.dp, Border, ShapeMd)

/** Panel con título: los de la ficha de una serie. */
@Composable
internal fun InfoPanel(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxHeight().panelSurface().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Color.White, fontSize = Text14, fontWeight = FontWeight.Bold)
        // El contenido se centra en el alto que deja el título: los datos y el progreso no quedan pegados arriba con un hueco debajo.
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) { content() }
    }
}

/** Etiqueta rellena de una línea. Con una letra grande hay que dar su [lineHeight]: la heredada del tema la recortaría. */
@Composable
internal fun Chip(text: String, background: Color = White20, content: Color = Color.White, weight: FontWeight = FontWeight.Normal, fontSize: TextUnit = Text14, lineHeight: TextUnit = TextUnit.Unspecified) {
    Text(text, color = content, fontSize = fontSize, lineHeight = lineHeight, fontWeight = weight, maxLines = 1,
        modifier = Modifier.clip(ShapePill).background(background).padding(horizontal = 12.dp, vertical = 4.dp))
}

/** Fondo y letra de una nota en porcentaje: verde desde [good], ámbar desde [fair] y roja por debajo. */
internal fun scoreColors(percent: Int, good: Int, fair: Int): Pair<Color, Color> = when {
    percent >= good -> ScoreGood to Color.White
    percent >= fair -> ScoreFair to Color.Black
    else -> ScoreBad to Color.White
}
