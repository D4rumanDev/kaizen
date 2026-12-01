package app.kaizen.source

import app.kaizen.pojos.av1.SeriesKind

/**
 * Los formatos de AniList y todo lo que la app sabe de cada uno, en una sola tabla: cómo se llama, a qué clase pertenece, con qué otros formatos se busca y se confunde, y qué
 * tipo de serie (`SeriesKind`) es. El emparejado, la comparación de las dudas, las etiquetas, las estadísticas y el esquema de la web leen de aquí y no repiten la lista.
 */
object AnilistFormat {
    /**
     * Un formato. [group]: «serie» (TV, TV corto y ONA), «pelicula» o «corto» (OVA, especial y música). [searchIn]: los formatos en los que buscar la entrada propia cuando el
     * título dice que es de este formato (vacío si el título no lo dice nunca: una serie). [tv]: si es una serie de TV con la que una película, un OVA o un especial no se enlaza
     * (el ONA es de la clase serie pero no cuenta). [twin]: el formato que AniList y las webs reparten por igual con este (OVA y especial).
     */
    class Info(
        val code: String, val label: String, val shortLabel: String, val group: String, val kind: SeriesKind,
        val searchIn: List<String> = emptyList(), val tv: Boolean = false, val twin: String? = null
    )

    private val ALL = listOf(
        Info("TV", "Serie de TV", "Serie", "serie", SeriesKind.ANIME, tv = true),
        Info("TV_SHORT", "TV corto", "Serie corta", "serie", SeriesKind.ANIME, tv = true),
        Info("ONA", "ONA", "ONA", "serie", SeriesKind.ANIME),
        Info("MOVIE", "Película", "Película", "pelicula", SeriesKind.MOVIE, searchIn = listOf("MOVIE")),
        Info("OVA", "OVA", "OVA", "corto", SeriesKind.OVA, searchIn = listOf("OVA", "ONA", "SPECIAL"), twin = "SPECIAL"),
        Info("SPECIAL", "Especial", "Especial", "corto", SeriesKind.SPECIAL, searchIn = listOf("SPECIAL", "OVA"), twin = "OVA"),
        Info("MUSIC", "Música", "Música", "corto", SeriesKind.SPECIAL)
    )
    private val BY_CODE = ALL.associateBy { it.code }

    /** Los códigos de AniList que existen (comprobados por introspección en graphql.anilist.co el 2026-11-04). */
    val codes: Set<String> = BY_CODE.keys

    /** El nombre en español; un código que no se conoce se devuelve tal cual y null sigue siendo null. */
    fun label(code: String?): String? = code?.let { BY_CODE[it]?.label ?: it }

    /** El nombre corto de las estadísticas; un código que no se conoce se devuelve tal cual. */
    fun shortLabel(code: String): String = BY_CODE[code]?.shortLabel ?: code

    /** La clase de un formato: serie, película o corto; null si no se conoce. */
    fun group(code: String?): String? = BY_CODE[code]?.group

    /** Los formatos en los que buscar un título que dice ser de [code] (vacío si no es película, OVA ni especial). */
    fun searchIn(code: String?): List<String> = BY_CODE[code]?.searchIn.orEmpty()

    /** Si [code] es una serie de TV (TV o TV corto), con la que una película, un OVA o un especial no se enlaza. */
    fun isTv(code: String?): Boolean = BY_CODE[code]?.tv == true

    /** Si [a] y [b] son el mismo formato o gemelos (OVA y especial). */
    fun same(a: String?, b: String?): Boolean = a == b || (a != null && BY_CODE[a]?.twin == b)

    /** El tipo de serie de la app; sin formato o desconocido, serie de TV como siempre. */
    fun kind(code: String?): SeriesKind = BY_CODE[code]?.kind ?: SeriesKind.ANIME
}
