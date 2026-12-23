@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)

package app.kaizen.tv.ui.components

import app.kaizen.tv.ui.touchClick
import app.kaizen.tv.ui.theme.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawerItemDefaults
import androidx.tv.material3.Text
import app.kaizen.R
import app.kaizen.commons.KaizenSettings
import androidx.compose.ui.text.style.TextOverflow
import app.kaizen.tv.ui.*
import androidx.tv.material3.NavigationDrawerScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState

/** Ancho de cada entrada con el menú abierto. */
private val SIDEBAR_OPEN_WIDTH = 180.dp

/** Una cabecera del menú lateral. */
internal class Header(val id: Int, val title: String)

internal fun iconFor(id: Int): Int = when (id) {
    MainSections.HOME -> R.drawable.header_ic_home
    MainSections.FAVORITES -> R.drawable.header_ic_heart
    MainSections.STATUS -> R.drawable.header_ic_list
    MainSections.LAST_SEEN -> R.drawable.header_ic_record
    MainSections.STAFF -> R.drawable.header_ic_star_heart
    MainSections.BEST -> R.drawable.header_ic_trending
    MainSections.BESTGLOBAL -> R.drawable.header_ic_trophy
    MainSections.SEARCH -> R.drawable.header_ic_search
    MainSections.EMISSION -> R.drawable.header_ic_emision
    MainSections.SOURCES -> R.drawable.settings_ic_server
    else -> R.drawable.header_bottom_settings
}


/** Entradas del menú lateral (id, título): las secciones visibles (también «Fuentes», que se ordena y se oculta como las demás) y «Configuración». También las usa el menú de la ficha. */
internal fun menuRows(): List<Pair<Int, String>> {
    val hidden = KaizenSettings.hiddenRows
    return MainSections.ordered().filter { it.first !in hidden } + (MainSections.TOOLS to "Configuración")
}


/**
 * El menú lateral de la pantalla principal: una entrada por sección; con el menú cerrado la elegida va en azul lleno (aunque tenga el foco) y con él abierto solo se ve el foco, siempre en blanco (también sobre la elegida, para que no cambie de color al desplazarse) y el resto apagado.
 * Con la interfaz grande no cabe: se desplaza y el foco lleva la lista a la entrada enfocada.
 */
@Composable
internal fun NavigationDrawerScope.KaizenSidebar(
    headers: List<Header>,
    current: Int,
    headerRequesters: Map<Int, FocusRequester>,
    onMenuFocus: (Boolean) -> Unit,
    onFocusedHeader: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true
) {
    val sourcesBadge = rememberSourcesBadge()
    val continueBadge = rememberContinueBadge()
    // Con la interfaz grande el menú no cabe: se desplaza, y el foco lleva la lista a la entrada enfocada.
    Box(Modifier.fillMaxHeight().background(SurfaceDark).padding(horizontal = 8.dp)) {
    Column(
        Modifier.align(Alignment.Center).verticalScroll(rememberScrollState())
            // Al entrar desde el contenido con la flecha izquierda el foco va a la entrada de la sección en uso (no a la que quede a la
            // altura del elemento, y no a «Inicio»: eso cambiaba de sección y recargaba la página). Sin ella, a la primera.
            .focusEnter { (headerRequesters[current] ?: headers.firstOrNull()?.let { headerRequesters[it.id] }) ?: FocusRequester.Default }
            .onFocusChanged { onMenuFocus(it.hasFocus) }
            .focusGroup()
    ) {
        headers.forEach { header ->
            val press = remember { MutableInteractionSource() }
            val badge = when (header.id) {
                MainSections.SOURCES -> sourcesBadge
                MainSections.LAST_SEEN -> continueBadge
                else -> null
            }
            SidebarItem(
                header, selected = header.id == current, badge = badge, press = press, onClick = { onSelect(header.id) },
                // Con el dedo (tableta): TV Material solo atiende al mando, así que el toque se añade aparte (ver touchClick).
                // [enabled] = false (la ficha mientras carga): nada enfocable, para que el foco no caiga en «Inicio» y se lo quite después la portada.
                // Va en cada entrada y no en el grupo: `focusProperties` no atraviesa un `focusGroup`.
                modifier = Modifier.focusProperties { canFocus = enabled }.focusRequester(headerRequesters.getValue(header.id))
                    .touchClick(source = press) { onSelect(header.id) }
                    .onFocusChanged { if (it.isFocused) onFocusedHeader(header.id) }
            )
        }
    }
    }
}

/**
 * Una entrada del menú. Es el `NavigationDrawerItem` de TV Material con ancho abierto propio: la biblioteca lo fija en 256 dp y no deja
 * cambiarlo (acotarlo desde fuera lo centraba y cortaba el icono).
 */
@Composable
private fun NavigationDrawerScope.SidebarItem(
    header: Header,
    selected: Boolean,
    badge: MenuBadge?,
    press: MutableInteractionSource,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val open = hasFocus
    val pressed = press.rememberShowPressed()
    // Con el menú abierto, «Fuentes» dice además la causa.
    val cause = badge?.line?.takeIf { header.id == MainSections.SOURCES }
    val width by animateDpAsState(if (open) SIDEBAR_OPEN_WIDTH else NavigationDrawerItemDefaults.CollapsedDrawerItemWidth, label = "ancho")
    ListItem(
        selected = selected,
        onClick = onClick,
        interactionSource = press,
        // La sección en uso va en gris claro y lleno; el foco, en blanco; el resto, apagado: se distinguen a primera vista. Pulsada, en azul claro con letra blanca
        // (ni el blanco del foco ni el azul de la sección en uso), un momento: así se nota que se ha pulsado.
        colors = ListItemDefaults.colors(
            containerColor = if (pressed) AccentLight else Color.Transparent,
            contentColor = when {
                pressed -> Color.White
                open -> MaterialTheme.colorScheme.onSurface
                else -> Color.White.copy(alpha = 0.55f)
            },
            // Con el menú abierto el blanco del foco ya dice dónde estás: la sección en uso no va en azul (con el foco bajando por la lista salían dos resaltes a la vez y el azul se apagaba al cambiar de sección).
            selectedContainerColor = if (pressed) AccentLight else if (open) Color.Transparent else Accent,
            selectedContentColor = if (open && !pressed) MaterialTheme.colorScheme.onSurface else Color.White,
            focusedContainerColor = if (pressed) AccentLight else Color.White, focusedContentColor = if (pressed) Color.White else SurfaceDark,
            // Al arrancar con mando el foco entra en la sección en uso con el menú aún cerrado: ahí se queda en azul (con el blanco, el azul desaparecía al cabo de un segundo).
            focusedSelectedContainerColor = if (pressed) AccentLight else if (open) Color.White else Accent,
            focusedSelectedContentColor = if (pressed || !open) Color.White else SurfaceDark,
            pressedContainerColor = AccentLight, pressedContentColor = Color.White,
            pressedSelectedContainerColor = AccentLight, pressedSelectedContentColor = Color.White
        ),
        // El mismo redondeo que el resto de la interfaz (antes, píldora) y tamaños de la propuesta.
        shape = ListItemDefaults.shape(ShapeMd),
        leadingContent = { MenuIcon(iconFor(header.id), badge) },
        supportingContent = cause?.let { line ->
            { AnimatedVisibility(open) { Text(line, fontSize = Text12, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        },
        headlineContent = {
            AnimatedVisibility(open, enter = NavigationDrawerItemDefaults.ContentAnimationEnter, exit = NavigationDrawerItemDefaults.ContentAnimationExit) {
                Text(header.title, fontSize = Text14, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        modifier = modifier.width(width).height(if (cause == null) 56.dp else 64.dp).pressedScale(pressed)
    )
}
