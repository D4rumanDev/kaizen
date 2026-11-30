@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.kaizen.tv.details

import app.kaizen.tv.ui.theme.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import app.kaizen.tv.ui.SourcesHealth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.NavigationDrawer
import app.kaizen.tv.ui.MainSections
import app.kaizen.tv.ui.TVMain
import app.kaizen.tv.ui.components.Header
import app.kaizen.tv.ui.components.KaizenSidebar
import app.kaizen.tv.ui.components.menuRows
import app.kaizen.tv.ui.screens.FixedContentArea

/** El menú lateral de la pantalla principal también en la ficha (flecha izquierda): elegir una sección cierra las fichas y vuelve a ella. */
@Composable
fun FichaMenu(onSection: (Int) -> Unit, loading: Boolean = false, content: @Composable () -> Unit) {
    // Como en la pantalla principal, «Fuentes» lleva el piloto de estado y no un engranaje.
    val health = remember { SourcesHealth.current() }
    // Las mismas entradas que el menú de la pantalla principal (búsqueda y configuración van en su barra superior, no en el menú).
    val headers = remember { menuRows().filter { it.first != MainSections.SEARCH && it.first != MainSections.TOOLS }.map { Header(it.first, it.second) } }
    val requesters = remember(headers) { headers.associate { it.id to FocusRequester() } }
    // La sección donde estaba la pantalla principal: el foco entra en ella y elegirla solo cierra las fichas, sin recargar nada.
    val origin = remember { TVMain.currentSection }
    // Es el mismo menú de la pantalla principal; cargando no hay nada más enfocable (`enabled`).
    NavigationDrawer(drawerContent = {
        KaizenSidebar(headers, origin, health, requesters, onMenuFocus = {}, onFocusedHeader = {}, onSelect = onSection, enabled = !loading)
    }) {
        // Como en la pantalla principal: al abrir el menú el contenido no se redimensiona, se desplaza hacia la derecha y se recorta.
        FixedContentArea(content)
    }
}

/** Hueco con la forma de la ficha (portada, título, texto, botones y fila de episodios) mientras llega: mismas medidas, sin foco, con un latido suave. */
@Composable
fun FichaSkeleton() {
    val pulse by rememberInfiniteTransition(label = "fichaSkeleton").animateFloat(
        initialValue = 0.45f, targetValue = 1f, label = "fichaSkeletonAlpha",
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse)
    )
    @Composable
    fun Bar(modifier: Modifier) = Box(modifier.clip(RoundedCornerShape(4.dp)).background(White10))
    Column(Modifier.fillMaxSize().background(Background).graphicsLayer { alpha = pulse }) {
        Row(Modifier.fillMaxWidth().height(DetailHeaderMinHeight + 40.dp).padding(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 40.dp, bottom = 20.dp)) {
            Bar(Modifier.width(DetailPosterWidth).fillMaxHeight())
            Spacer(Modifier.width(32.dp))
            Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                Bar(Modifier.width(120.dp).height(16.dp))
                Bar(Modifier.fillMaxWidth(0.6f).height(36.dp))
                Bar(Modifier.fillMaxWidth(0.4f).height(24.dp))
                Bar(Modifier.fillMaxWidth().weight(1f))
                Bar(Modifier.width(220.dp).height(48.dp))
            }
        }
        Bar(Modifier.padding(start = ContentPaddingHorizontal, top = DetailSectionSpacing, bottom = 8.dp).width(140.dp).height(20.dp))
        Row(Modifier.padding(start = ContentPaddingHorizontal), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(PosterHorizontalSpacing)) {
            repeat(3) { Bar(Modifier.width(EpisodeCardWidth).height(EpisodeImageHeight + 50.dp)) }
        }
    }
}
