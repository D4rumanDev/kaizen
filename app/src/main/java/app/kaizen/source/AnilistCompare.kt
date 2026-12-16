package app.kaizen.source

/** Cuánto coincide un dato de la serie local con el del anime de AniList, para pintarlo (verde, ámbar, rojo o gris). */
internal enum class Match { SAME, CLOSE, DIFFERENT, UNKNOWN }

/** Comparaciones de la revisión: cada una dice si el dato de las fuentes y el de AniList coinciden. */
internal object AnilistCompare {
    /** El candidato para el matcher: sus nombres de AniList y, como sinónimos, los [extraNames] (los de las fichas ya enlazadas a ese anime): pasan por el mismo cálculo, con la misma regla de temporada. */
    private fun matcherCandidate(candidate: FichaData, extraNames: List<String> = emptyList()): AnilistMatcher.Candidate? =
        AnilistMatcher.Candidate(candidate.anilistId ?: return null, candidate.formato, candidate.romaji, candidate.english, candidate.native, candidate.sinonimos + extraNames, candidate.anio)

    /** El parecido del título de las fuentes con los de AniList (el del emparejado, con el matcher de ahora y sus bonos: para el nivel y el descarte); null sin datos. */
    fun titleScore(local: String?, candidate: FichaData?, extraNames: List<String> = emptyList()): Double? {
        if (local.isNullOrBlank() || candidate == null) return null
        return AnilistMatcher.score(AnilistMatcher.normalize(local), matcherCandidate(candidate, extraNames) ?: return null)
    }

    /** El mismo parecido sin bonos y entre 0 y 1 ([AnilistMatcher.similarity]): el que se enseña y el que entra en [parecido]; null sin datos. */
    fun titleSimilarity(local: String?, candidate: FichaData?, capped: Boolean = true, extraNames: List<String> = emptyList()): Double? {
        if (local.isNullOrBlank() || candidate == null) return null
        return AnilistMatcher.similarity(AnilistMatcher.normalize(local), matcherCandidate(candidate, extraNames) ?: return null, capped)
    }

    /**
     * El nombre de la serie frente a los de las fichas ya enlazadas a ese anime ([linkedNames]): igual, parecido o sin dato. Es un campo más de la revisión (como los géneros): que no se
     * parezca no resta ni es «distinto» (cada web nombra como quiere), solo no confirma. Con la misma regla de temporada que el resto ([AnilistMatcher.similarity]).
     */
    fun linked(local: String?, linkedNames: List<String>): Match {
        if (local.isNullOrBlank() || linkedNames.isEmpty()) return Match.UNKNOWN
        val similarity = AnilistMatcher.similarity(AnilistMatcher.normalize(local), AnilistMatcher.Candidate(-1L, null, null, null, null, linkedNames, null))
        return when { similarity >= 0.95 -> Match.SAME; similarity >= 0.7 -> Match.CLOSE; else -> Match.UNKNOWN }
    }

    fun title(local: String?, candidate: FichaData?): Match {
        val score = titleScore(local, candidate) ?: return Match.UNKNOWN
        return when { score >= 0.95 -> Match.SAME; score >= 0.7 -> Match.CLOSE; else -> Match.DIFFERENT }
    }

    /** Los géneros de las fuentes (slugs) frente a los de AniList: se comparan los que AniList tiene, por cuántos de los más cortos coinciden. */
    fun genres(local: Collection<String>, candidate: Collection<String>): Match {
        val mine = GenreNames.anilistSet(local)
        if (mine.isEmpty() || candidate.isEmpty()) return Match.UNKNOWN
        val shared = mine.count { it in candidate }.toDouble() / minOf(mine.size, candidate.size)
        return when { shared >= 0.6 -> Match.SAME; shared >= 0.3 -> Match.CLOSE; else -> Match.DIFFERENT }
    }

    /** «En emisión» o «finalizada» de las fuentes frente al estado de AniList; sin dato o con un estado intermedio, desconocido. */
    fun status(localAiring: Boolean?, candidateStatus: String?): Match = when {
        localAiring == null -> Match.UNKNOWN
        candidateStatus == "RELEASING" -> if (localAiring) Match.SAME else Match.DIFFERENT
        candidateStatus == "FINISHED" -> if (localAiring) Match.DIFFERENT else Match.SAME
        else -> Match.UNKNOWN
    }

    /** El estudio de las fuentes frente a los de AniList (sin mirar mayúsculas ni signos). */
    fun studio(local: String?, candidate: String?): Match {
        if (local.isNullOrBlank() || candidate.isNullOrBlank()) return Match.UNKNOWN
        // «8bit» y «8-bit» son el mismo estudio: se comparan sin espacios.
        val a = AnilistMatcher.normalize(local).replace(" ", ""); val b = AnilistMatcher.normalize(candidate).replace(" ", "")
        return if (a == b || a in b || b in a) Match.SAME else Match.DIFFERENT
    }

    /**
     * Un dato comparado con su peso: lo que resta del parecido si difiere (la mitad si solo se parece). [main] marca los datos principales (año y episodios): si no se pudieron
     * comparar, el parecido no llega a 100 % ([MISSING_MAIN] por cada uno). Lo que coincide no resta; un dato que falta resta [missing] (un punto: no saber no es lo mismo que coincidir),
     * salvo en los principales, que limitan en lugar de restar.
     */
    class Fact(val label: String, val match: Match, val weight: Double, val main: Boolean = false, val missing: Double = 0.0) {
        val penalty: Double get() = when (match) { Match.DIFFERENT -> weight; Match.CLOSE -> weight / 2; Match.UNKNOWN -> if (main) 0.0 else missing; else -> 0.0 }
    }

    /** Lo que resta un dato (o el título) del parecido, en tanto por uno, con su nombre y el motivo («distinto», «sin dato»…) para decirlo en pantalla. */
    class Deduction(val label: String, val amount: Double, val reason: String = "")

    /** El parecido ([value], de 0 a 1), lo que resta cada cosa ([deductions]) y, si faltan datos principales, el máximo al que se limita ([limit]) y cuáles faltan ([limitedBy]). */
    class Parecido(val value: Double, val deductions: List<Deduction>, val limit: Double?, val limitedBy: List<String>)

    /** Lo que resta cada dato que difiere, según la fuerza de la prueba (constitución §4.3): fuertes (año, episodios, idMal), formato, medios (estado, estudio), duración y géneros. */
    const val W_YEAR = 0.30
    const val W_EPISODES = 0.40
    const val W_MAL = 0.40
    const val W_FORMAT = 0.25
    const val W_MEDIUM = 0.10
    const val W_DURATION = 0.10

    /** Lo que baja el máximo del parecido por cada dato principal (año, episodios) que no se pudo comparar. */
    const val MISSING_MAIN = 0.05

    /** Lo que resta un dato que no se pudo comparar (formato, estado, estudio) y cada género de AniList que las webs no tienen: un punto. */
    const val MISSING_OTHER = 0.01
    const val MISSING_GENRE = 0.01

    /**
     * Parecido mínimo para darla por buena sin preguntar (con las demás condiciones de [auto]) y por debajo del cual se descarta (50 %, decidido por el usuario el 8-dic-2026: una duda que se parece menos que eso no se une). Medidos con una rejilla
     * (`ParecidoRejillaTest`): el título que decide ([auto], `title`) lleva los bonos del emparejador (hasta +0,09) y el parecido que se enseña no, así que una aceptación de antes
     * (título 0,75, Nisekoi) puede mostrar 66 %; 0,65 conserva las aceptaciones de antes salvo el 0,8 % (71 de 9 328 en la rejilla con hasta seis datos más): títulos de 0,70 a 0,80 con bonos de 0,06 o más, o con un formato «parecido», que pasan a preguntar (la dirección segura); sin bonos y con el formato igual no se pierde ninguna. Desde el 8-dic-2026 el umbral de descarte es 0,50
     * (antes 0,25, con dos datos distintos): un título de 85 % o más con año y episodios distintos (un remake con el mismo nombre) llega como mucho a 30 % y también se descarta. La escala nueva descarta más que la de antes porque
     * cada dato en contra resta: el descarte («no se vuelve a preguntar») es lo que hay que vigilar al probarla.
     */
    const val ACCEPT_FROM = 0.65
    const val REJECT_BELOW = 0.50

    /**
     * El parecido de la serie con su anime: empieza en 1 y solo resta (no hay bonos, no pasa de 1). Resta lo que falta al [title] (el parecido del nombre sin bonos) y la
     * penalización de cada dato de [facts] que difiere; con año o episodios sin comparar no llega a 1. Nunca baja de 0.
     */
    fun parecido(title: Double, facts: List<Fact>, extra: List<Deduction> = emptyList()): Parecido {
        val t = title.coerceIn(0.0, 1.0)
        val deductions = buildList {
            if (t < 1.0) add(Deduction("título", 1.0 - t))
            facts.filter { it.penalty > 0.0 }.forEach { add(Deduction(it.label, it.penalty, when (it.match) { Match.CLOSE -> "parecido"; Match.DIFFERENT -> "distinto"; else -> NO_DATA })) }
            addAll(extra.filter { it.amount > 0.0 })
        }
        val missing = facts.filter { it.main && it.match == Match.UNKNOWN }.map { it.label }
        val limit = if (missing.isEmpty()) null else 1.0 - MISSING_MAIN * missing.size
        val raw = (1.0 - deductions.sumOf { it.amount }).coerceIn(0.0, 1.0)
        return Parecido(if (limit == null) raw else minOf(raw, limit), deductions, limit, missing)
    }

    /** Lo que se hace con una serie dudosa por lo que dicen todos sus datos: darla por buena, descartarla o preguntar. */
    enum class Auto { ACCEPT, REJECT, ASK }

    /**
     * Se da por buena sin preguntar solo si el año y los episodios coinciden, ningún dato difiere, al menos tres coinciden y el título y el
     * parecido total son altos; para aceptar, el total se calcula sin el tope del título ([acceptOverall]). Se descarta si el parecido total baja del 50 %, sean cuantos sean los datos que difieren. El resto lo decide el usuario.
     */
    fun auto(title: Double, year: Match, episodes: Match, others: List<Match>, format: Match = Match.UNKNOWN, overall: Double? = null, acceptOverall: Double? = overall): Auto {
        // El formato solo puede frenar (distinto, o de otra clase) y nunca sumar: casi todo es «TV» y que coincida no prueba nada.
        val strict = if (format == Match.SAME) Match.UNKNOWN else format
        val known = (listOf(year, episodes, strict) + others).filter { it != Match.UNKNOWN }
        val different = known.count { it == Match.DIFFERENT }
        val same = known.count { it == Match.SAME }
        // Sin el parecido ya calculado (solo las pruebas): una aproximación con los datos que llegan sin nombre, todos como medios; `compare` siempre pasa el suyo.
        val similarity = overall ?: parecido(title, listOf(Fact("año", year, W_YEAR, true), Fact("episodios", episodes, W_EPISODES, true), Fact("formato", strict, W_FORMAT)) + others.map { Fact("dato", it, W_MEDIUM) }).value
        return when {
            year == Match.SAME && episodes == Match.SAME && different == 0 && same >= 3 && title >= 0.7 && (acceptOverall ?: similarity) >= ACCEPT_FROM - 1e-9 -> Auto.ACCEPT
            similarity < REJECT_BELOW - 1e-9 -> Auto.REJECT
            else -> Auto.ASK
        }
    }

    /** Cuántos de los datos duros (año, episodios, formato, id MAL) son distintos: lo que separa un parecido bajo por datos que faltan de uno bajo porque no es el mismo anime. */
    fun hardDifferences(year: Match, episodes: Match, format: Match, mal: Match): Int = listOf(year, episodes, format, mal).count { it == Match.DIFFERENT }

    /**
     * El formato de la web frente al de AniList: igual, de la misma clase o de otra (una película no es una serie). OVA y especial cuentan como iguales: AniList y las webs reparten
     * lo mismo entre ellos y restar por llamarlo «Especial» u «OVA» sería un error. La música (también de la clase «corto»), TV, TV_SHORT y ONA solo se parecen a los de su clase.
     */
    fun format(local: String?, candidate: String?): Match = when {
        local == null || candidate == null -> Match.UNKNOWN
        AnilistFormat.same(local, candidate) -> Match.SAME
        AnilistFormat.group(local)?.let { it == AnilistFormat.group(candidate) } == true -> Match.CLOSE
        else -> Match.DIFFERENT
    }

    /** Hasta cuántos episodios llega, como mucho, una OVA o un especial (lo normal son 1 a 4 y raro pasar de 6); las películas son 1. */
    const val SHORT_MAX = 6

    /** Desde cuántos episodios es ya una temporada de serie (TV u ONA larga): un cour son 12 o 13. */
    const val SEASON_MIN = 12

    /**
     * Si los episodios de las webs ([local]) y los emitidos de AniList ([aired]) difieren tanto que no pueden ser el mismo anime: el mayor llega a una temporada (desde [SEASON_MIN]) y el
     * menor cabe en una OVA o un especial (hasta [SHORT_MAX]) o es un tercio o menos. Con números pequeños (1 frente a 3, 2 frente a 6: una película y una OVA corta) no se decide por los episodios. El doble exacto no cuenta (las webs juntan a menudo dos cours: 24 frente a 12), y si la web
     * está en emisión y tiene menos que AniList solo puede ser que aún no los haya subido todos ([localAiring]).
     */
    fun episodesFarApart(local: Int?, aired: Int?, localAiring: Boolean?): Boolean {
        if (local == null || aired == null || local <= 0 || aired <= 0) return false
        val lo = minOf(local, aired)
        val hi = maxOf(local, aired)
        if (hi == 2 * lo) return false
        if (local < aired && localAiring == true) return false
        return hi >= SEASON_MIN && (lo <= SHORT_MAX || hi >= 3 * lo)
    }

    /** Un parecido nunca se redondea hacia arriba (99,6 % no es 100 %) y lo que resta nunca se redondea a 0: 100 % solo sale sin restas. */
    private fun floorPercent(x: Double): Int = Math.floor(x * 100 + 1e-9).toInt()
    private fun ceilPercent(x: Double): Int = Math.ceil(x * 100 - 1e-9).toInt()

    /**
     * Lo que escribe la pantalla de dudas, sin lógica en la pantalla: el parecido (y su número, para el color) y lo que resta cada cosa. El máximo por datos principales
     * que no se pudieron comparar se escribe como una resta más, con lo que de verdad recorta (decidido por el usuario el 11-dic-2026); si las demás ya dejan el número por debajo, no sale.
     */
    fun summary(c: Compared): Summary {
        val percent = c.overall?.let(::floorPercent)
        val cut = c.limit?.let { 1.0 - c.deductions.sumOf { d -> d.amount } - it }?.takeIf { it > 1e-9 }
        val all = c.deductions + listOfNotNull(cut?.let { Deduction(c.limitedBy.joinToString(" y "), it, NO_DATA) })
        val deductions = all.map { Triple(it.label.replaceFirstChar(Char::uppercase) + if (it.reason.isEmpty()) "" else " · ${it.reason}", "−${ceilPercent(it.amount)} %", it.reason) }
        return Summary(
            parecido = "${percent?.toString() ?: "…"} %",
            percent = percent,
            deductions = deductions.map { (name, amount, _) -> name to amount },
            // Los géneros que faltan porque las webs no dan ninguno son falta de dato, no una diferencia.
            noData = deductions.filter { (name, _, reason) -> reason == NO_DATA || (c.genres == Match.UNKNOWN && name.startsWith("Géneros")) }.map { (name, _, _) -> name }.toSet(),
            partial = c.limitedBy.isNotEmpty()
        )
    }

    /** El motivo de una resta por un dato que no se pudo comparar. */
    private const val NO_DATA = "sin dato"

    /** El texto de la pantalla de dudas: el [parecido] y su número ([percent]), lo que resta cada cosa ([deductions]: nombre y cantidad), cuáles de ellas son por falta de dato ([noData]) y si quedó el año o los episodios sin comparar ([partial]). */
    class Summary(val parecido: String, val percent: Int?, val deductions: List<Pair<String, String>>, val noData: Set<String>, val partial: Boolean)

    /** El formato que dice el propio título de la serie («… OVA», «… Movie»), para cuando la web no da el suyo; null si no dice nada. */
    fun titleFormat(name: String?): String? = AnilistMatcher.split(AnilistMatcher.normalize(name)).format

    /** Todo lo que se compara de una serie dudosa, calculado una vez en [compare]: cada dato, el parecido total y qué hacer con ella; la pantalla solo lo pinta. */
    class Compared(
        val aired: Int?, val year: Match, val episodes: Match, val genres: Match, val status: Match, val studio: Match, val format: Match, val mal: Match,
        val sharedName: String?, val overall: Double?, val auto: Auto?, val duration: Match = Match.UNKNOWN,
        /** El parecido del nombre sin bonos (0 a 1), lo que resta cada cosa y el límite por datos que faltan; vacíos sin título. */
        val similarity: Double? = null, val deductions: List<Deduction> = emptyList(), val limit: Double? = null, val limitedBy: List<String> = emptyList(),
        /** La carátula de la web frente a la de AniList ([CoverMatch]): igual o sin saber; lo que resta por no reconocerse va en [deductions]. */
        val cover: Match = Match.UNKNOWN
    )

    /**
     * Compara los datos que dan las webs ([localYear]…, [names] = sus otros nombres) con la ficha de AniList [candidate] (null: aún no está, todo «sin dato»). Es el único sitio que
     * decide qué datos cuentan en el parecido total ([overall], con el [title] ya calculado) y en la resolución sin preguntar ([auto]); un dato nuevo se añade aquí y en ningún otro.
     * [overall] es null sin [title], y [auto] sin [title] o sin [candidate]. Con los episodios muy distintos ([episodesFarApart]) la serie se descarta sin más (REJECT): una OVA no es la serie; salvo que el `idMal` coincida, que es la mejor prueba y manda. Con el `idMal` de la web y el de AniList distintos (los dos existen) es otro anime: se descarta sin más, sea cual sea el parecido.
     */
    fun compare(
        candidate: FichaData?, title: Double?, localYear: Int?, localEpisodes: Int?, localGenres: Collection<String>, localAiring: Boolean?, localStudio: String?, localFormat: String?,
        localMal: Long?, names: List<String>, localDuration: Int? = null, similarity: Double? = null, uncapped: Double? = similarity, cover: Match = Match.UNKNOWN, coverPenalty: Double = 0.0
    ): Compared {
        val aired = airedEpisodes(candidate)
        val year = year(localYear, candidate?.anio)
        val episodes = episodes(localEpisodes, aired)
        val genres = genres(localGenres, candidate?.generos.orEmpty())
        val status = status(localAiring, candidate?.estado)
        val studio = studio(localStudio, candidate?.estudio)
        val format = format(localFormat, candidate?.formato)
        val mal = mal(localMal, candidate?.idMal)
        val duration = duration(localDuration, localEpisodes, candidate?.duracion, candidate?.episodios)
        val shared = candidate?.let { sharedName(names, it.nombres) }
        // Un nombre compartido suma como coincidencia; no tenerlo no resta (cada web pone los nombres que quiere).
        // La carátula igual también es una coincidencia; no reconocerla no cuenta como dato distinto.
        val others = listOf(genres, status, studio, mal, if (shared != null) Match.SAME else Match.UNKNOWN, cover)
        // La duración (solo de fichas de un episodio) suma o resta en el parecido total, pero es un dato débil (hay muchos OVA de 24-25 min): en [auto] solo puede frenar (distinta)
        // y nunca completar las coincidencias que hacen falta para darla por buena; tampoco descarta sola (hacen falta dos que difieran).
        val forAuto = others + if (duration == Match.SAME) Match.UNKNOWN else duration
        // Un solo cálculo para mostrar y para decidir: el título sin bonos (o el dado) y cada dato con su peso.
        // Sin la ficha de AniList (aún no descargada) no hay nada que comparar: los datos que faltan no restan.
        val missingOther = if (candidate == null) 0.0 else MISSING_OTHER
        val facts = listOf(
            Fact("año", year, W_YEAR, true), Fact("episodios", episodes, W_EPISODES, true), Fact("id de MyAnimeList", mal, W_MAL), Fact("formato", format, W_FORMAT, missing = missingOther),
            Fact("estado", status, W_MEDIUM, missing = missingOther), Fact("estudio", studio, W_MEDIUM, missing = missingOther), Fact("duración", duration, W_DURATION)
        )
        // Un punto por cada género de AniList que las webs no tienen (4 géneros y las webs solo uno: 3 puntos).
        val mine = GenreNames.anilistSet(localGenres)
        val genresMissing = candidate?.generos.orEmpty().count { it !in mine }
        val genresDeduction = Deduction("géneros", MISSING_GENRE * genresMissing, "faltan $genresMissing")
        // La carátula que no se reconoce resta como mucho 10 puntos ([CoverHash.penalty]).
        val shown = listOf(genresDeduction, Deduction("carátula", if (cover == Match.SAME) 0.0 else coverPenalty, "distinta"))
        fun overall(nameScore: Double?, extra: List<Deduction>) = title?.let { parecido(nameScore ?: it, facts, extra) }
        val resemblance = overall(similarity, shown)
        // El tope del título se enseña y evita descartar, pero no sirve para aceptar sin preguntar.
        val acceptOverall = overall(uncapped, shown)?.value
        // La carátula frena una aceptación pero no descarta sola: una de cada cuatro series buenas no se reconoce.
        val rejectOverall = overall(similarity, listOf(genresDeduction))?.value
        return Compared(
            aired, year, episodes, genres, status, studio, format, mal, shared,
            overall = resemblance?.value,
            auto = if (title == null || candidate == null) null
                else verdict(title, year, episodes, forAuto, format, mal, cover, rejectOverall, acceptOverall, resemblance?.value, episodesFar = episodesFarApart(localEpisodes, aired, localAiring)),
            duration = duration,
            similarity = title?.let { (similarity ?: it).coerceIn(0.0, 1.0) }, deductions = resemblance?.deductions.orEmpty(), limit = resemblance?.limit, limitedBy = resemblance?.limitedBy.orEmpty(),
            cover = cover
        )
    }

    /**
     * Qué hacer con la serie, de más fuerte a más débil: el `idMal` distinto (o los episodios muy lejanos sin `idMal` que coincida) la descarta sin más; si no, lo que dice [auto]
     * con el parecido sin la carátula para descartar ([rejectOverall]) y sin el tope del título para aceptar ([acceptOverall]). Con el parecido que se enseña ([shown], con la resta
     * de la carátula) por debajo del corte y algún dato duro distinto también se descarta (si solo faltan datos o la carátula no se reconoce, se pregunta); y con la carátula igual
     * no se descarta por parecido bajo: lo decide una persona.
     */
    private fun verdict(
        title: Double, year: Match, episodes: Match, others: List<Match>, format: Match, mal: Match, cover: Match,
        rejectOverall: Double?, acceptOverall: Double?, shown: Double?, episodesFar: Boolean
    ): Auto {
        if (mal == Match.DIFFERENT || (mal != Match.SAME && episodesFar)) return Auto.REJECT
        val base = auto(title, year, episodes, others, format, rejectOverall, acceptOverall)
        val lowWithHardDifference = base == Auto.ASK && shown != null && shown < REJECT_BELOW - 1e-9 && hardDifferences(year, episodes, format, mal) >= 1
        val decided = if (lowWithHardDifference) Auto.REJECT else base
        return if (decided == Auto.REJECT && cover == Match.SAME) Auto.ASK else decided
    }

    /**
     * La duración en minutos de la ficha de la web frente a la de AniList, solo si las dos son de un único episodio (una película, un OVA o un especial): ahí los episodios no
     * distinguen (1 frente a 1) y la duración sí (90 min frente a 25). Una serie larga tiene la duración de un capítulo y no dice nada del conjunto. Las webs redondean: coinciden dentro
     * de 5 min o el 10 %, se parecen dentro de 10 min o el 20 %. Una web que no da la duración, o una ficha sin un único episodio, queda en [Match.UNKNOWN]: no suma ni resta.
     */
    fun duration(local: Int?, localEpisodes: Int?, candidate: Int?, candidateEpisodes: Int?): Match {
        if (local == null || candidate == null || local <= 0 || candidate <= 0 || localEpisodes != 1 || candidateEpisodes != 1) return Match.UNKNOWN
        val gap = kotlin.math.abs(local - candidate)
        val big = maxOf(local, candidate)
        return when {
            gap <= maxOf(5, big / 10) -> Match.SAME
            gap <= maxOf(10, big / 5) -> Match.CLOSE
            else -> Match.DIFFERENT
        }
    }

    /** El nombre sin mayúsculas ni signos, conservando las letras de cualquier alfabeto: `AnilistMatcher.normalize` deja solo a-z y 0-9 y un nombre en japonés quedaría vacío o igual a otro con el mismo resto latino. */
    private fun nameKey(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** Letras y dígitos mínimos de un nombre para que cuente como coincidencia: «2», «OVA» o «Final» los comparten series distintas y no prueban nada. */
    const val MIN_NAME_KEY = 6

    /**
     * El nombre de AniList (romaji, inglés, nativo o sinónimo) que es igual, sin mirar mayúsculas ni signos, a algún otro nombre que da la web ([local], sin su título principal);
     * null si no hay ninguno. Que no coincidan no prueba nada (cada web pone los nombres que quiere), así que solo sirve para confirmar, nunca para descartar ni para puntuar.
     */
    fun sharedName(local: List<String>, candidate: List<String>): String? {
        val wanted = local.map(::nameKey).filter { it.length >= MIN_NAME_KEY }.toSet()
        if (wanted.isEmpty()) return null
        return candidate.firstOrNull { nameKey(it) in wanted }
    }

    /** El id de MyAnimeList que da la web frente al de AniList: si coinciden es el mismo anime; si no, no. */
    fun mal(local: Long?, candidate: Long?): Match = when {
        local == null || candidate == null -> Match.UNKNOWN
        local == candidate -> Match.SAME
        else -> Match.DIFFERENT
    }

    fun year(local: Int?, candidate: Int?): Match = when {
        local == null || candidate == null -> Match.UNKNOWN
        local == candidate -> Match.SAME
        LinkEvidence.yearsClose(local, candidate) -> Match.CLOSE
        else -> Match.DIFFERENT
    }

    /** Los episodios que AniList ya ha emitido (si sigue en emisión, hasta el anterior al próximo) o, si no, los totales. */
    fun airedEpisodes(candidate: FichaData?): Int? =
        candidate?.proximoEpisodio.takeIf { candidate?.estado == "RELEASING" }?.let { it - 1 } ?: candidate?.episodios

    fun episodes(local: Int?, aired: Int?): Match = when {
        local == null || aired == null || aired <= 0 -> Match.UNKNOWN
        local == aired -> Match.SAME
        kotlin.math.abs(local - aired) <= 1 -> Match.CLOSE
        // Las fuentes juntan a menudo las dos partes (cours) que AniList cuenta aparte: 24 frente a 12.
        local == 2 * aired -> Match.CLOSE
        else -> Match.DIFFERENT
    }
}
