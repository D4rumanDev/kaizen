package app.kaizen.tv.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlin.math.abs

/**
 * Los botones y entradas de menú de TV Material (`Button`, `IconButton`, `NavigationDrawerItem`) solo responden al mando: en una tableta, o con un ratón, tocarlos no hace
 * nada (comprobado el 29-nov-2026: tocar una entrada del menú lateral y el engranaje no cambiaba de sección ni abría Ajustes). Este modificador añade el toque: un dedo que
 * baja y sube sobre el componente sin moverse más que el margen del sistema llama a [onClick]. Observa en la pasada inicial y **consume el «subir»** del toque que reconoce, de
 * modo que si el componente ya atendiera el toque por su cuenta no se ejecuta dos veces; el mando sigue pasando por el `onClick` del propio componente.
 * Con [source], el dedo también avisa de que pulsa (el componente solo lo hace con el mando): ver [rememberShowPressed].
 */
@Composable
internal fun Modifier.touchClick(enabled: Boolean = true, source: MutableInteractionSource? = null, onClick: () -> Unit): Modifier {
    val current by rememberUpdatedState(onClick)
    val slop = LocalViewConfiguration.current.touchSlop
    return pointerInput(enabled, slop) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val press = PressInteraction.Press(down.position)
            source?.tryEmit(press)
            val up = waitForUpOrCancellation(PointerEventPass.Initial)
            source?.tryEmit(if (up == null) PressInteraction.Cancel(press) else PressInteraction.Release(press))
            up ?: return@awaitEachGesture
            if (abs(up.position.x - down.position.x) <= slop && abs(up.position.y - down.position.y) <= slop) {
                up.consume()
                current()
            }
        }
    }
}
