package app.kaizen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.tv.ui.theme.Accent
import app.kaizen.tv.ui.theme.Text14

/** Qué hace un toque en una tarjeta de capítulo. */
internal enum class TapAction { SELECT, ACTIVATE }

/**
 * Con el dedo (tableta) no hay foco: tocar una tarjeta de capítulo la reproducía al instante y no había forma de verla antes (el panel de datos y el título entero salen con el
 * foco). El primer toque la **selecciona** y el segundo hace lo de siempre. Solo si la tarjeta ofrece ficha ([hasFicha]) y no es una tele, que se maneja con el mando: allí OK
 * sigue activando a la primera.
 */
internal fun tapAction(television: Boolean, hasFicha: Boolean, selected: Boolean): TapAction =
    if (!television && hasFicha && !selected) TapAction.SELECT else TapAction.ACTIVATE

/** La tarjeta seleccionada con el dedo: solo una a la vez en toda la aplicación (tocar otra pasa la selección). */
internal object TouchSelection {
    var current: Any? by mutableStateOf(null)
}

/**
 * Las dos acciones de una tarjeta seleccionada, sobre la tarjeta: reproducir el capítulo (o reanudarlo) y abrir la ficha de la serie. En una tarjeta alta (la portada) van una
 * sobre otra y centradas, para no tapar el título; en una baja y ancha («Seguir viendo»), una al lado de la otra.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SelectionActions(onPlay: () -> Unit, onFicha: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (maxHeight >= 150.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SelectionButton("Reproducir", Accent, onPlay, Modifier.fillMaxWidth())
                SelectionButton("Ficha", Color.Black.copy(alpha = 0.8f), onFicha, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectionButton("Reproducir", Accent, onPlay, Modifier.weight(1.4f))
                SelectionButton("Ficha", Color.Black.copy(alpha = 0.8f), onFicha, Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SelectionButton(label: String, background: Color, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.heightIn(min = 44.dp).background(background, RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = Text14, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp))
    }
}
