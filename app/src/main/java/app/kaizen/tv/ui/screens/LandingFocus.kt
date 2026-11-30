package app.kaizen.tv.ui.screens

/**
 * Las decisiones de foco de la pantalla principal, sin pantalla: qué hacer con el foco al arrancar, al cerrar el panel de orden y al pulsar Atrás. [LandingScreen] solo
 * las ejecuta. Antes estaban repartidas en condiciones dentro de varios `LaunchedEffect`, y eran justo las que fallaban en una tableta (menú abierto al iniciar).
 */
internal enum class InitialFocus {
    /** El foco ya está donde debe (o el usuario ya entró en el contenido): se deja de intentar. */
    DONE,
    /** Televisión sin foco todavía: se pide en el menú lateral (se reintenta mientras el contenido carga). */
    REQUEST_MENU,
    /** Sin mando el menú no debe quedar enfocado (lo abriría): se suelta el foco. */
    CLEAR_MENU,
    /** Sin mando y nada enfocado: no se hace nada, se vuelve a mirar. */
    WAIT
}

/** Qué hacer con el foco en este instante del arranque. Con mando el menú lo toma; sin mando (tableta, móvil) nunca. */
internal fun initialFocus(television: Boolean, contentFocused: Boolean, menuFocused: Boolean): InitialFocus = when {
    television && (contentFocused || menuFocused) -> InitialFocus.DONE
    television -> InitialFocus.REQUEST_MENU
    menuFocused -> InitialFocus.CLEAR_MENU
    else -> InitialFocus.WAIT
}

/** Cuántas veces se mira el foco al arrancar: con mando hasta que el contenido deja de competir; sin mando basta un instante. */
internal fun initialFocusTries(television: Boolean): Int = if (television) 30 else 6

/** A dónde va el foco cuando se quita el panel de orden de la derecha. */
internal enum class PanelCloseFocus { MENU, CLEAR, NONE }

/**
 * Cerrar el panel. Con mando, si no hay tarjetas a las que volver (un filtro que no deja ninguna) o el foco quedó en la tira del borde, pasa al menú lateral. Con el dedo
 * ([touch]) no hay un foco al que volver y llevarlo al menú lo abriría: solo se suelta si estaba en la tira.
 */
internal fun panelCloseFocus(touch: Boolean, stripFocused: Boolean, contentFocused: Boolean): PanelCloseFocus = when {
    !touch && (stripFocused || !contentFocused) -> PanelCloseFocus.MENU
    touch && stripFocused -> PanelCloseFocus.CLEAR
    else -> PanelCloseFocus.NONE
}

/** Qué hace Atrás en la pantalla principal. */
internal enum class BackAction { CLOSE_PANEL, FOCUS_MENU, LEAVE }

/** Primero cierra el panel de la derecha si está abierto; luego, desde el contenido, abre el menú; desde el menú, avisa de que otra pulsación sale. */
internal fun backAction(sidePanelOpen: Boolean, contentFocused: Boolean): BackAction = when {
    sidePanelOpen -> BackAction.CLOSE_PANEL
    contentFocused -> BackAction.FOCUS_MENU
    else -> BackAction.LEAVE
}
