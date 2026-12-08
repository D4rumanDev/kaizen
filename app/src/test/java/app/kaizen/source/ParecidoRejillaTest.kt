package app.kaizen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rejilla de casos sintéticos: compara la decisión de la resolución automática de antes del 1-dic-2026 (parecido total con pesos 3:1 y umbrales 0,9 y 0,4) con la de ahora
 * (parecido que empieza en 1 y solo resta). Mide cuántas decisiones cambian y fija que lo documentado como clarísimo sigue igual. Los casos son todas las combinaciones, no una
 * muestra real: no dice con qué frecuencia ocurren, y no sustituye a medir con los datos de las webs de las dudosas (no van en las copias de la tele).
 */
class ParecidoRejillaTest {
    private val matches = listOf(Match.SAME, Match.CLOSE, Match.DIFFERENT, Match.UNKNOWN)
    private val titles = (2..20).map { it * 0.05 }

    /** La fórmula y las decisiones de antes, tal como estaban en `AnilistCompare`. */
    private fun oldOverall(title: Double, others: List<Match>): Double {
        val known = others.filter { it != Match.UNKNOWN }
        val points = known.sumOf { when (it) { Match.SAME -> 1.0; Match.CLOSE -> 0.5; else -> 0.0 } }
        return (3 * title.coerceIn(0.0, 1.0) + points) / (3 + known.size)
    }

    private fun oldAuto(title: Double, year: Match, episodes: Match, others: List<Match>, format: Match): AnilistCompare.Auto {
        val strict = if (format == Match.SAME) Match.UNKNOWN else format
        val known = (listOf(year, episodes, strict) + others).filter { it != Match.UNKNOWN }
        val different = known.count { it == Match.DIFFERENT }
        val same = known.count { it == Match.SAME }
        val overall = oldOverall(title, listOf(year, episodes, strict) + others)
        return when {
            year == Match.SAME && episodes == Match.SAME && different == 0 && same >= 3 && title >= 0.7 && overall >= 0.9 -> AnilistCompare.Auto.ACCEPT
            known.size >= 2 && different >= 2 && overall < 0.4 -> AnilistCompare.Auto.REJECT
            else -> AnilistCompare.Auto.ASK
        }
    }

    private fun cases(): Sequence<Pair<Double, List<Match>>> = sequence {
        for (t in titles) for (y in matches) for (e in matches) for (f in matches) for (o1 in matches) for (o2 in matches) for (o3 in matches) yield(t to listOf(y, e, f, o1, o2, o3))
    }

    @Test
    fun `cuantas decisiones cambian con la escala nueva`() {
        var total = 0; var toAsk = 0; var toAccept = 0; var toReject = 0; var rejectsBefore = 0
        for ((t, m) in cases()) {
            total++
            val others = listOf(m[3], m[4], m[5])
            val before = oldAuto(t, m[0], m[1], others, m[2])
            val after = AnilistCompare.auto(t, m[0], m[1], others, m[2])
            if (before == AnilistCompare.Auto.REJECT) rejectsBefore++
            if (before != after) when (after) { AnilistCompare.Auto.ASK -> toAsk++; AnilistCompare.Auto.ACCEPT -> toAccept++; else -> toReject++ }
        }
        println("REJILLA aceptar>=${AnilistCompare.ACCEPT_FROM} descartar<${AnilistCompare.REJECT_BELOW}: casos=$total cambian=${toAsk + toAccept + toReject} (a preguntar=$toAsk, a aceptar=$toAccept, a descartar=$toReject; descartaba antes=$rejectsBefore)")
    }

    /** Las aceptaciones exigen año y episodios iguales: los casos con hasta seis datos más (géneros, estado, estudio, idMal, nombre compartido, duración), que son los que puede tener `compare`. */
    private fun acceptCases(): Sequence<Pair<Double, List<Match>>> = sequence {
        for (t in titles) for (f in matches) for (o1 in matches) for (o2 in matches) for (o3 in matches) for (o4 in matches) for (o5 in matches) for (o6 in matches)
            yield(t to listOf(Match.SAME, Match.SAME, f, o1, o2, o3, o4, o5, o6))
    }

    private fun realAuto(t: Double, m: List<Match>, bonus: Double): AnilistCompare.Auto {
        val others = m.drop(3)
        val strict = if (m[2] == Match.SAME) Match.UNKNOWN else m[2]
        val p = AnilistCompare.parecido(t - bonus, listOf(AnilistCompare.Fact("a", m[0], AnilistCompare.W_YEAR, true), AnilistCompare.Fact("e", m[1], AnilistCompare.W_EPISODES, true),
            AnilistCompare.Fact("f", strict, AnilistCompare.W_FORMAT)) + others.map { AnilistCompare.Fact("o", it, AnilistCompare.W_MEDIUM) }).value
        return AnilistCompare.auto(t, m[0], m[1], others, m[2], overall = p)
    }

    @Test
    fun `con bonos en el titulo y hasta seis datos mas solo unas pocas aceptaciones de antes pasan a preguntar, nunca sin bonos ni con el formato igual`() {
        var oldAccepts = 0; var lowest = 2.0; var lowestP = 2.0; var worst = ""; var lost = 0; var lostClose = 0; val lostOther = ArrayList<String>()
        for (bonus in listOf(0.0, 0.03, 0.06, 0.09)) for ((t, m) in acceptCases()) {
            if (oldAuto(t, m[0], m[1], m.drop(3), m[2]) != AnilistCompare.Auto.ACCEPT) continue
            oldAccepts++
            if (t - bonus < lowest) lowest = t - bonus
            val others = m.drop(3)
            val strict = if (m[2] == Match.SAME) Match.UNKNOWN else m[2]
            val p = AnilistCompare.parecido(t - bonus, listOf(AnilistCompare.Fact("a", m[0], AnilistCompare.W_YEAR, true), AnilistCompare.Fact("e", m[1], AnilistCompare.W_EPISODES, true),
                AnilistCompare.Fact("f", strict, AnilistCompare.W_FORMAT)) + others.map { AnilistCompare.Fact("o", it, AnilistCompare.W_MEDIUM) }).value
            if (p < lowestP) { lowestP = p; worst = "t=$t bono=$bonus $m" }
            if (realAuto(t, m, bonus) != AnilistCompare.Auto.ACCEPT) { lost++; if (m[2] == Match.CLOSE) lostClose++ else lostOther.add("t=$t bono=$bonus $m") }
        }
        println("REJILLA parecido minimo de las aceptaciones de antes=$lowestP en $worst; perdidas=$lost (con formato parecido=$lostClose, otras=${lostOther.size}) ${lostOther.take(5)}")
        assertTrue(oldAccepts > 0)
        // Lo que se pierde (pasa a preguntar, la dirección segura) es un 1 % como mucho y solo con bonos en el título o con un formato parecido: sin bonos y con el formato igual no se pierde nada.
        assertTrue("perdidas $lost de $oldAccepts", lost * 100 <= oldAccepts)
        assertTrue("sin bonos y formato igual: $lostOther", lostOther.none { it.contains("bono=0.0 ") })
        println("REJILLA aceptaciones de antes con hasta 6 datos mas=$oldAccepts titulo minimo sin bonos=$lowest")
    }

    @Test
    fun `lo documentado como clarisimo no cambia`() {
        val s = Match.SAME; val d = Match.DIFFERENT; val u = Match.UNKNOWN
        // Nisekoi: título 0,75 con año, episodios y tres datos más iguales se acepta, como antes.
        assertEquals(AnilistCompare.Auto.ACCEPT, AnilistCompare.auto(0.75, s, s, listOf(s, s, s)))
        // Con un título flojo, o un dato en contra, o sin datos suficientes, se pregunta.
        assertEquals(AnilistCompare.Auto.ASK, AnilistCompare.auto(0.5, s, s, listOf(s, s, s)))
        assertEquals(AnilistCompare.Auto.ASK, AnilistCompare.auto(0.9, s, s, listOf(d, s, s)))
        assertEquals(AnilistCompare.Auto.ASK, AnilistCompare.auto(0.9, s, u, listOf(s, s, u)))
        assertEquals(AnilistCompare.Auto.REJECT, AnilistCompare.auto(0.2, d, d, listOf(u, d, u)))
    }

    @Test
    fun `ninguna aceptacion de antes pasa a preguntar y un titulo casi perfecto con ano y episodios distintos se pregunta`() {
        var oldAccepts = 0
        for ((t, m) in cases()) {
            val others = listOf(m[3], m[4], m[5])
            if (oldAuto(t, m[0], m[1], others, m[2]) == AnilistCompare.Auto.ACCEPT) {
                oldAccepts++
                assertEquals("título $t $m", AnilistCompare.Auto.ACCEPT, AnilistCompare.auto(t, m[0], m[1], others, m[2]))
            }
        }
        assertTrue(oldAccepts > 0)
        // Año y episodios distintos (30 % y 40 %): el parecido nunca pasa de 30 % y, por debajo del 50 %, se descarta (decidido el 8-dic-2026; antes, con el título perfecto o casi, se preguntaba por si era un remake con el mismo nombre).
        assertEquals(AnilistCompare.Auto.REJECT, AnilistCompare.auto(1.0, Match.DIFFERENT, Match.DIFFERENT, emptyList()))
        assertEquals(AnilistCompare.Auto.REJECT, AnilistCompare.auto(0.9, Match.DIFFERENT, Match.DIFFERENT, emptyList()))
        assertEquals(AnilistCompare.Auto.REJECT, AnilistCompare.auto(0.8, Match.DIFFERENT, Match.DIFFERENT, emptyList()))
        assertEquals(AnilistCompare.Auto.REJECT, AnilistCompare.auto(0.95, Match.DIFFERENT, Match.DIFFERENT, emptyList()))
        // El límite exacto (título 80 %, año distinto: 100 − 20 − 30 = 50 %) pregunta, también con el error de la coma flotante.
        assertEquals(AnilistCompare.Auto.ASK, AnilistCompare.auto(0.8, Match.DIFFERENT, Match.SAME, emptyList()))
    }
}
