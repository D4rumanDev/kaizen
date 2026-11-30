@file:OptIn(ExperimentalFoundationApi::class)

package app.kaizen.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.commons.KaizenSettings
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * Si la tarjeta que contiene este texto tiene el foco. [FocusCard] lo publica; los textos que se desplazan lo leen. Es un `compositionLocalOf` (no estático): al cambiar el foco solo se
 * recomponen los textos que lo leen y no el contenido entero de la tarjeta.
 */
internal val LocalCardFocused = compositionLocalOf { false }

/** Cuánto tarda en empezar a moverse el texto una vez pasado el retardo del foco, y la pausa entre vuelta y vuelta. */
private val MARQUEE_START = 500.milliseconds
private val MARQUEE_REPEAT = 1500.milliseconds
private val MARQUEE_SPEED: Dp = 40.dp

/**
 * ¿Se desplaza un título largo? Solo con el foco en la tarjeta y con las animaciones encendidas (con [animationScale] a 0, «Animaciones: desactivadas» en Configuración › Pantalla, se
 * queda el texto cortado con «…», sin movimiento).
 */
internal fun marqueeActive(focused: Boolean, animationScale: Float): Boolean = focused && animationScale > 0f

/**
 * Verdadero cuando ya pasó el retardo del panel de datos con el foco quieto en la tarjeta ([focusPanelDelayMs]). El texto empieza a moverse a la vez que sale el panel, así «foco quieto»
 * significa una sola cosa y pasar de una tarjeta a otra mientras se navega no anima nada.
 */
@Composable
private fun rememberMarqueeStarted(): Boolean {
    val active = marqueeActive(LocalCardFocused.current, KaizenSettings.animationScale)
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        started = false
        if (active) {
            delay(focusPanelDelayMs())
            started = true
        }
    }
    return started && active
}

/**
 * El texto de una tarjeta: [lines] líneas con «…» al final y, si es de una sola línea, con el foco quieto sobre la tarjeta se desplaza para poder leerse entero. Los de varias líneas no se
 * mueven (cambiar a una sola línea haría saltar la tarjeta). Antes del retardo se queda como siempre, con la elipsis: no se ve cortado en seco al enfocar.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CardText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    minLines: Int = lines,
    fontWeight: FontWeight? = null
) {
    val scrolling = lines == 1 && rememberMarqueeStarted()
    if (scrolling) {
        Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
            modifier = modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = MARQUEE_START.inWholeMilliseconds.toInt(), repeatDelayMillis = MARQUEE_REPEAT.inWholeMilliseconds.toInt(), velocity = MARQUEE_SPEED))
    } else {
        Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight, minLines = minLines, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)
    }
}
