package app.kaizen.control

import app.kaizen.commons.sync.Removals

/**
 * Las claves que la acción `REMOVE` de ADB puede quitar: solo favoritos (`f/fuente:slug`) y capítulos vistos (`r/fuente:slug#número`), por claves portables
 * (las mismas de la sincronización, sin ids locales). El progreso, los estados de serie y los enlaces con AniList no se quitan por aquí.
 */
object RemoveKeys {
    /** Tope de claves por llamada: una corrección puntual, no un borrado masivo. */
    const val MAX = 50

    sealed class Parsed {
        class Ok(val keys: List<String>) : Parsed()
        class Error(val reason: String) : Parsed()
    }

    /** Las claves de [raw] (separadas por comas) si todas valen; si alguna no, el motivo, sin quitar nada. */
    fun parse(raw: String?): Parsed {
        val keys = raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (keys.isEmpty()) return Parsed.Error("Faltan las claves (--es keys \"f/fuente:slug,r/fuente:slug#1.0\")")
        if (keys.size > MAX) return Parsed.Error("Demasiadas claves: ${keys.size} (máximo $MAX)")
        val invalid = keys.count { key -> Removals.parse(key)?.let { !it.progress && !it.status && !it.link } != true }
        if (invalid > 0) return Parsed.Error("$invalid clave(s) no válidas: solo f/fuente:slug y r/fuente:slug#número")
        return Parsed.Ok(keys)
    }
}
