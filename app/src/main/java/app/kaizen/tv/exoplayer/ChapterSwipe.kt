package app.kaizen.tv.exoplayer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Recorrido mínimo del dedo para contar como deslizamiento. */
private val MIN_SWIPE = 64.dp

/**
 * Dirección de un deslizamiento: 1 hacia arriba, -1 hacia abajo y 0 si no cuenta. Cuenta si recorre al menos [min] y es más vertical que horizontal (el doble), de modo que
 * arrastrar la barra de tiempo o la fila de capítulos de lado no se confunde con él.
 */
internal fun verticalSwipe(dx: Float, dy: Float, min: Float): Int = when {
    abs(dy) < min || abs(dy) < 2 * abs(dx) -> 0
    dy < 0 -> 1
    else -> -1
}

/**
 * Pantalla táctil (tableta): en la tele la fila de capítulos se abre con la flecha abajo desde la barra de tiempo; con el dedo, deslizar hacia arriba la abre ([onUp]) y hacia
 * abajo la cierra ([onDown]). Observa los toques en la pasada inicial sin consumirlos mientras no sea un deslizamiento (los botones, la barra de tiempo y el toque que muestra u
 * oculta los controles siguen igual); al reconocerlo, consume el resto del gesto para que no cuente además como un toque.
 */
@Composable
internal fun Modifier.chapterSwipes(onUp: () -> Unit, onDown: () -> Unit): Modifier {
    val minSwipe = with(LocalDensity.current) { MIN_SWIPE.toPx() }
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    return pointerInput(minSwipe) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == first.id } ?: break
                if (!change.pressed) break
                val direction = verticalSwipe(change.position.x - first.position.x, change.position.y - first.position.y, minSwipe)
                if (direction == 0) continue
                if (direction > 0) up() else down()
                // El resto del gesto, hasta levantar el dedo, se consume: `detectTapGestures` no cancela por arrastrar, así que el «subir» contaba como un toque y los
                // controles se ocultaban (y los capítulos se cerraban) en el mismo instante en que se abrían.
                change.consume()
                while (true) {
                    val next = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == first.id } ?: break
                    next.consume()
                    if (!next.pressed) break
                }
                break
            }
        }
    }
}
