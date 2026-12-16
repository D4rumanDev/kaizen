package app.kaizen.source

/**
 * Comprobación de un enlace con AniList ya guardado: el título de la ficha de la fuente (su slug) tiene que parecerse a algún nombre del
 * anime enlazado (romaji, inglés, nativo o sinónimos, como en el emparejado). Un enlace que no pasa viene de una serie mezclada o de un
 * emparejado antiguo: no se usa para unir series y el emparejado lo rehace.
 */
internal object AnilistLinkCheck {
    /** Parecido mínimo del slug con el título del anime; los enlaces buenos quedan muy por encima y los equivocados cerca de cero. */
    const val MIN_SIMILARITY = 0.35

    private val SLUG_NOISE = setOf("latino", "castellano", "sub", "espanol", "online", "hd")

    /** Un texto (slug o nombre) como título comparable: sin guiones ni palabras de versión («latino», «castellano»…). */
    private fun cleanTitle(text: String): String =
        AnilistMatcher.normalize(text.replace('-', ' ')).split(' ').filter { it.isNotEmpty() && it !in SLUG_NOISE }.joinToString(" ")

    /** El slug de una ficha como título comparable. */
    internal fun slugTitle(slug: String): String = cleanTitle(slug)

    /**
     * Los títulos con que se juzga una ficha, el mejor primero: el nombre que le da su fuente (conserva lo que el slug pierde, como «iDOLM@STER» o «Ψ», y a veces es otro
     * título) y su slug. Es la única definición: el emparejado, la comprobación de enlaces y las series unidas parten de aquí.
     */
    internal fun titles(slug: String, name: String?): List<String> =
        listOfNotNull(name?.let(::cleanTitle), slugTitle(slug)).filter { it.isNotEmpty() }.distinct()

    /** Si algún título de la ficha ([slug] y [name]) se parece a algún nombre de [candidate] y es de su temporada (ver [fitsTitle]). */
    fun fits(slug: String, candidate: AnilistMatcher.Candidate, name: String? = null): Boolean = titles(slug, name).any { fitsTitle(it, candidate) }

    /**
     * Si el [title] se parece a algún nombre de [candidate] y ese nombre es de la misma temporada: «x-2nd-season» no es el anime «X» ni «x» es
     * «X 2nd Season», aunque el título casi coincida (la temporada distinta solo resta en el emparejado, y aquí lo único que sumaba era el parecido).
     */
    private fun fitsTitle(title: String, candidate: AnilistMatcher.Candidate): Boolean {
        val season = AnilistMatcher.split(title).season
        // «fruits-basket-2019» no es el anime de 2001: un año del slug que no cuadra (con un año de margen) con el del anime lo rechaza.
        val year = AnilistMatcher.split(title).year
        if (!LinkEvidence.yearsClose(year, candidate.year)) return false
        val sameSeason = candidate.names.filter { AnilistMatcher.split(AnilistMatcher.normalize(it)).season == season }
        if (sameSeason.isEmpty()) return false
        return AnilistMatcher.score(title, AnilistMatcher.Candidate(candidate.id, candidate.format, sameSeason.first(), null, null, sameSeason.drop(1), candidate.year)) >= MIN_SIMILARITY
    }

    /** Si el slug dice película, OVA o especial y el anime enlazado es una serie de TV (ver [AnilistMatcher.formatClash]); con los nombres guardados basta, el formato va en [titles]. */
    internal fun formatClashes(slug: String, titles: AnimeFichaDao.Titles?): Boolean {
        titles ?: return false
        return AnilistMatcher.formatClash(slugTitle(slug), titles.formato, listOfNotNull(titles.tituloRomaji, titles.tituloIngles))
    }

    /** Lo que hay que rehacer: las [rows] (sin repetir), de ellas [weak] «probable» aplicados solo por el nombre y [format] «sin resultado» de película, OVA o especial. */
    class Redo(val rows: List<AnimeFuente>, val weak: Int, val format: Int)

    /**
     * Las filas automáticas que hay que quitar para que el emparejado las rehaga: las que no valen ([inconsistent]) y, una sola vez cada migración (los indicadores [withEvidence] y
     * [withFormat]), los «probable» aplicados solo por el nombre (criterio por pruebas) y las «sin resultado» cuyo slug dice película, OVA o especial (búsqueda por formato).
     * Nunca una fila del usuario ni un descarte del usuario («descartado») ni una mezcla («mezcla»).
     */
    fun redo(all: Collection<AnimeFuente>, titles: Map<Long, AnimeFichaDao.Titles>, ficha: (Long) -> AnimeFicha?, withEvidence: Boolean, withFormat: Boolean, nameOf: (String, String) -> String? = { _, _ -> null }, webMal: (String, String) -> Long? = { _, _ -> null }): Redo {
        val bad = LinkedHashMap<Pair<String, String>, AnimeFuente>()
        inconsistent(all, titles, webMal, nameOf, ficha).forEach { bad[it.fuente to it.slug] = it }
        var weak = 0
        var format = 0
        for (it in all) {
            if (it.origen != AnimeFuente.AUTO || (it.fuente to it.slug) in bad) continue
            val byEvidence = withEvidence && it.estado == AnimeFuente.APLICADO && it.nivel == "probable"
            val byFormat = withFormat && it.estado == AnimeFuente.SIN_RESULTADO && it.nivel != "descartado" && it.nivel != "mezcla" && AnilistMatcher.searchPlan(slugTitle(it.slug)) != null
            if (byEvidence) weak++ else if (byFormat) format++ else continue
            bad[it.fuente to it.slug] = it
        }
        return Redo(bad.values.toList(), weak, format)
    }

    /** Todos los nombres de la ficha guardada (con sinónimos), leídos de su JSON; null si no se puede leer. */
    private fun candidateOf(ficha: AnimeFicha): AnilistMatcher.Candidate? = FichaData.ofAnilist(ficha)?.let { data ->
        AnilistMatcher.Candidate(ficha.anilistId, ficha.formato, ficha.tituloRomaji, ficha.tituloIngles, ficha.tituloNativo, data.sinonimos, ficha.anio)
    }

    /**
     * Si el enlace de [slug] tiene sentido: null si no hay títulos con los que juzgar (ficha sin descargar o ilegible). Primero con los
     * títulos ya normalizados en [titles] (barato) y, solo si no pasan, con todos los nombres de la ficha ([ficha]).
     */
    fun consistent(slug: String, titles: AnimeFichaDao.Titles?, name: () -> String? = { null }, ficha: () -> AnimeFicha? = { null }): Boolean? {
        if (titles == null || (titles.tituloRomaji.isNullOrBlank() && titles.tituloIngles.isNullOrBlank())) return null
        val quick = AnilistMatcher.Candidate(titles.anilistId, null, titles.tituloRomaji, titles.tituloIngles, null)
        val slugTitle = slugTitle(slug)
        val bySlug = verdict(slugTitle, quick, ficha)
        if (bySlug == true) return true
        // El nombre de la fuente solo se mira (una consulta) si el slug no basta: casi todos los enlaces se deciden por el slug.
        val nameTitle = name()?.let(::cleanTitle)?.takeIf { it.isNotEmpty() && it != slugTitle } ?: return bySlug
        val byName = verdict(nameTitle, quick, ficha)
        return if (byName == true) true else bySlug ?: byName
    }

    /** Si el [title] cuadra con el anime: con los títulos guardados ([quick]) y, si el título lleva año (no lo lleva el guardado) o no basta, con la ficha completa. */
    private fun verdict(title: String, quick: AnilistMatcher.Candidate, ficha: () -> AnimeFicha?): Boolean? {
        if (AnilistMatcher.split(title).year == null && fitsTitle(title, quick)) return true
        val full = ficha()?.let(::candidateOf) ?: return null
        return fitsTitle(title, full)
    }

    /**
     * Si la ficha de la web y el anime de AniList comparten el id de MyAnimeList ([web] = el de la ficha web): es la prueba más fuerte que hay y manda sobre el parecido de títulos
     * (`romelia-senki` frente a «Romelia Senki: Maou wo Taoshita Nochi mo Jinrui Yabasou dakara Guntai Soshiki shita»: título corto contra uno larguísimo, mismo `idMal`).
     */
    internal fun sameMal(web: Long?, ficha: AnimeFicha?): Boolean = web != null && ficha?.malId == web

    /** El nombre que da la fuente a una ficha, leído del catálogo (una consulta por ficha, solo cuando el slug no basta). */
    internal val catalogName: (String, String) -> String? = { fuente, slug -> runCatching { app.kaizen.source.catalogDao.nameOf(fuente, slug) }.getOrNull() }

    /** Las fichas (fuente, slug) cuyo enlace automático no se parece a su anime, según los nombres guardados en `CatalogDB`: no unen series. */
    fun doubtful(rows: Collection<AnimeFuente>): Set<Pair<String, String>> {
        val fichas = app.kaizen.database.CatalogDB.INSTANCE.animeFichaDao()
        val web = app.kaizen.database.CatalogDB.INSTANCE.webFichaDao()
        val start = System.nanoTime()
        var loads = 0
        val doubtful = inconsistent(rows, fichas.titles().associateBy { it.anilistId }, { f, s -> web.get(f, s)?.malId }, catalogName, { id -> loads++; fichas.get(id) }).map { it.fuente to it.slug }.toSet()
        app.kaizen.commons.DebugLog.detail("Medición") { "Enlaces dudosos: ${rows.size} filas, ${doubtful.size} dudosos, $loads fichas leídas enteras, ${(System.nanoTime() - start) / 1_000_000} ms" }
        return doubtful
    }

    /**
     * Las filas automáticas que no valen: las aplicadas cuyo anime no se parece a su ficha (según los nombres guardados) y las aplicadas o por revisar cuya ficha es una
     * película, un OVA o un especial enlazada a una serie de TV. El emparejado las rehace; las del usuario no se tocan.
     */
    fun inconsistent(rows: Collection<AnimeFuente>, titles: Map<Long, AnimeFichaDao.Titles>, webMal: (String, String) -> Long? = { _, _ -> null }, nameOf: (String, String) -> String? = { _, _ -> null }, ficha: (Long) -> AnimeFicha? = { null }): List<AnimeFuente> {
        if (verdicts.size > MAX_VERDICTS) verdicts.clear()
        return rows.filter { isInconsistent(it, titles, webMal, nameOf, ficha) }
    }

    /** Todo lo que decide el veredicto de una fila sin mirar la ficha completa ni el MAL de la web: la fila, y los títulos guardados de su anime. */
    private data class VerdictKey(val slug: String, val anilistId: Long, val estado: String, val nivel: String, val titles: AnimeFichaDao.Titles?)

    /**
     * Los veredictos ya calculados: comprobar los ~28.000 enlaces costaba unos 23 s de CPU cada vez (se repetía varias veces al día con el mismo resultado), y casi todos se deciden
     * solo con el slug y los títulos guardados. Solo se guardan esos; los que necesitan la ficha completa o el MAL de la web (pocos) se rehacen siempre, porque eso puede cambiar sin que cambie la clave.
     */
    private val verdicts = java.util.concurrent.ConcurrentHashMap<VerdictKey, Boolean>()
    private const val MAX_VERDICTS = 100_000

    private fun decided(key: VerdictKey, value: Boolean): Boolean { verdicts[key] = value; return value }

    /** Si el enlace automático [row] no vale (ver [inconsistent]): una regla por línea, de la más barata a la más cara. */
    private fun isInconsistent(row: AnimeFuente, titles: Map<Long, AnimeFichaDao.Titles>, webMal: (String, String) -> Long?, nameOf: (String, String) -> String?, ficha: (Long) -> AnimeFicha?): Boolean {
        val id = row.anilistId ?: return false
        if (row.origen != AnimeFuente.AUTO || (row.estado != AnimeFuente.APLICADO && row.estado != AnimeFuente.PENDIENTE)) return false
        val key = VerdictKey(row.slug, id, row.estado, row.nivel, titles[id])
        verdicts[key]?.let { return it }
        // Película, OVA o especial enlazada a una serie de TV: se decide por el slug y los títulos.
        if (formatClashes(row.slug, key.titles)) return decided(key, true)
        // Solo los aplicados por nombre se comprueban con el título: los de MAL y los de la web ya tienen una prueba mejor.
        if (row.estado != AnimeFuente.APLICADO || row.nivel == AnimeFuente.NIVEL_MAL || row.nivel == AnimeFuente.NIVEL_WEB) return decided(key, false)
        var usedFicha = false
        val full by lazy { ficha(id) }
        val consistent = consistent(row.slug, key.titles, { nameOf(row.fuente, row.slug) }) { usedFicha = true; full }
        // Con los títulos guardados bastó (o no hay con qué juzgar): el veredicto no depende de nada más y se guarda.
        if (!usedFicha) return decided(key, false)
        // Con la ficha completa: no vale si no se parece y la web no comparte el MAL (la ficha se lee una vez).
        return consistent == false && !sameMal(webMal(row.fuente, row.slug), full)
    }
}
