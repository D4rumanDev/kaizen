package app.kaizen.tv.settings

/** Lo que la pantalla de dudas de AniList cuenta del emparejado en segundo plano y si deja lanzarlo a mano. */
internal object MatchStatus {
    /** [canStart]: solo cuando el trabajo está encendido y dormido (entre pasadas); en marcha o en pausa ya está trabajando o reintentando solo. */
    data class State(val text: String, val canStart: Boolean)

    /** [activity] es lo que dice `AnilistSyncRunner.activity` (vacío = entre pasadas); [launched] es que ya se pulsó «Emparejar ahora» y aún no hay actividad. */
    fun of(enabled: Boolean, activity: String, launched: Boolean): State = when {
        !enabled -> State("Emparejado apagado (se enciende en Configuración › Biblioteca › Emparejado con AniList)", false)
        activity.isNotEmpty() -> State(activity, false)
        launched -> State("Arrancando el emparejado…", false)
        else -> State("Al día: vuelve a mirar cada 12 horas, o cuando quieras", true)
    }
}
