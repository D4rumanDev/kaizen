package app.kaizen.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/** Cuánto se encoge lo pulsado y cuánto dura como mínimo el aviso: un OK rápido o un toque dura menos de lo que el ojo capta. */
private const val PRESSED_SCALE = 0.95f
private val PRESS_MIN = 140.milliseconds

/**
 * Si hay que enseñar «pulsado»: mientras dura la pulsación (el OK del mando o el dedo) y, como mínimo, [PRESS_MIN] después. Sin esto el foco y la pulsación se veían
 * igual (borde y zoom del foco) y no había forma de saber si se había pulsado. Es la única definición: tarjetas, entradas de menú y botones leen de aquí.
 */
@Composable
internal fun MutableInteractionSource.rememberShowPressed(): Boolean {
    val pressed by collectIsPressedAsState()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) shown = true else if (shown) { delay(PRESS_MIN); shown = false }
    }
    return shown
}

/** Lo pulsado se hunde un poco (se lee al dibujar: la animación no recompone). Con «Animaciones: desactivadas» el cambio es inmediato, y el color sigue avisando. */
@Composable
internal fun Modifier.pressedScale(shown: Boolean): Modifier {
    val scale by animateFloatAsState(if (shown) PRESSED_SCALE else 1f, animationSpec = Motion.spec(90), label = "pressedScale")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
