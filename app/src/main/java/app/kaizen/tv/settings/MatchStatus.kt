package app.kaizen.tv.settings

/** Lo que la pantalla de dudas de AniList cuenta del emparejado en segundo plano. Solo informa: el trabajo se lanza solo (cada 12 horas). */
internal object MatchStatus {
    /** [activity] es lo que dice `AnilistSyncRunner.activity` (vacío = entre pasadas). */
    fun text(enabled: Boolean, activity: String): String = when {
        !enabled -> "Emparejado apagado (se enciende en Configuración › Biblioteca › Emparejado con AniList)"
        activity.isNotEmpty() -> activity
        else -> "Al día: vuelve a mirar cada 12 horas"
    }
}
