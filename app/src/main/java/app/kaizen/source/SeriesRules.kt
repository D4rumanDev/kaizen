package app.kaizen.source

/** Lo que los listados necesitan saber de las decisiones del usuario sobre series (por id de serie en texto): a qué serie pertenece una clave y si dos series se separaron. */
interface SeriesRules {
    /** La clave con la que se agrupa una serie. */
    fun canonical(key: String): String

    /** Si el usuario ha dicho que estas dos series no se juntan nunca. */
    fun isSplit(a: String, b: String): Boolean
}

/**
 * Las decisiones de verdad ([UserRules]). El id de una serie ya es su identidad (las uniones cambian los ids al reagrupar, no se guardan aparte), así que
 * [canonical] es la propia clave; dos series están separadas si alguna decisión *separar* une una ficha de cada una.
 */
object UserSeriesRules : SeriesRules {
    override fun canonical(key: String): String = key

    override fun isSplit(a: String, b: String): Boolean {
        val x = a.toLongOrNull() ?: return false
        val y = b.toLongOrNull() ?: return false
        return UserRules.separated(x, y)
    }
}
