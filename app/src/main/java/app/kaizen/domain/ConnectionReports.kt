package app.kaizen.domain

import app.kaizen.domain.ConnectionStats.Day
import app.kaizen.domain.ConnectionStats.ErrorRow
import app.kaizen.domain.ConnectionStats.Kind
import app.kaizen.domain.ConnectionStats.Row
import app.kaizen.domain.ConnectionStats.Speed
import app.kaizen.domain.ConnectionStats.TimeRow
import app.kaizen.domain.ConnectionStats.Total

// Agregados de [ConnectionStats]: funciones puras, para probarlas sin Android.

/** Intentos y fallos de [kind] en cada uno de los últimos [days] días (el último es hoy), también los días sin intentos. */
fun ConnectionStats.perDay(rows: List<Row>, kind: Kind, today: Long, days: Int): List<Day> {
    val byDay = rows.filter { it.kind == kind }.groupBy { it.day }
    return (today - days + 1..today).map { day ->
        val of = byDay[day].orEmpty()
        Day(day, of.sumOf { it.total }, of.sumOf { it.fail })
    }
}

/** Intentos y fallos de [kind] por día de la semana (lunes = 0), con los siete días aunque no haya datos. */
fun ConnectionStats.perWeekday(rows: List<Row>, kind: Kind): List<Total> {
    val byWeekday = rows.filter { it.kind == kind }.groupBy { weekdayOf(it.day) }
    return (0..6).map { weekday -> byWeekday[weekday].orEmpty().totalOf(WEEKDAYS[weekday]) }
}

/** Los intentos y fallos de estas filas, con el [name] dado. */
internal fun List<Row>.totalOf(name: String, worstWeekday: Int? = null) = Total(name, sumOf { it.fail }, sumOf { it.total }, worstWeekday)

/**
 * Las fuentes (o servidores) con intentos, de la que más falla a la que menos: por el porcentaje de fallos sobre el total de intentos y teniendo en cuenta
 * cuántos intentos lo respaldan ([Total.likelyFailRate]); salen también las que nunca han fallado. Con menos de [MIN_SAMPLE] intentos el porcentaje no
 * dice nada (1 de 1 sería «100 %») y van al final. Cada una lleva su peor día de la semana, si hay base ([MIN_WEEKDAY_SAMPLE] intentos ese día) y falló alguna vez.
 */
fun ConnectionStats.ranked(rows: List<Row>, kind: Kind): List<Total> =
    rows.filter { it.kind == kind }.groupBy { it.name }.map { (name, group) ->
        val worst = group.groupBy { weekdayOf(it.day) }
            .mapValues { (_, day) -> day.sumOf { it.fail } to day.sumOf { it.total } }
            .filter { (_, counts) -> counts.second >= MIN_WEEKDAY_SAMPLE && counts.first > 0 }
            .maxByOrNull { (_, counts) -> counts.first / counts.second.toFloat() }?.key
        group.totalOf(name, worst)
    }.filter { it.total > 0 }
        .sortedWith(compareBy<Total> { it.total < MIN_SAMPLE }.thenByDescending { it.likelyFailRate }.thenByDescending { it.total }.thenBy { it.name })

/** Los fallos de [kind] por causa, de la más frecuente a la menos. */
fun ConnectionStats.causes(errors: List<ErrorRow>, kind: Kind): List<Pair<Cause, Int>> =
    errors.filter { it.kind == kind }.groupBy { it.cause }.map { (cause, rows) -> cause to rows.sumOf { it.count } }
        .sortedWith(compareByDescending<Pair<Cause, Int>> { it.second }.thenBy { it.first.ordinal })

/** La causa más frecuente de los fallos de [name] ([kind]) que cuentan como suyos (sin [OUTSIDE_CAUSES]); null si no hay ninguno con causa. */
fun ConnectionStats.mainCause(errors: List<ErrorRow>, kind: Kind, name: String): Cause? =
    errors.filter { it.kind == kind && it.name == name && it.cause !in OUTSIDE_CAUSES }.groupBy { it.cause }.mapValues { (_, rows) -> rows.sumOf { it.count } }
        .maxWithOrNull(compareBy<Map.Entry<Cause, Int>> { it.value }.thenByDescending { it.key.ordinal })?.key

/** El tiempo de respuesta de cada nombre de [kind]: la media y el más lento, del más rápido al más lento por la media; solo los que tienen al menos [ConnectionStats.MIN_SAMPLE] intentos. */
fun ConnectionStats.speeds(rows: List<TimeRow>, kind: Kind): List<Speed> =
    rows.filter { it.kind == kind }.groupBy { it.name }.map { (name, group) ->
        val count = group.sumOf { it.count }
        Speed(name, count, if (count > 0) group.sumOf { it.totalMs } / count else 0L, group.maxOf { it.maxMs })
    }.filter { it.count >= MIN_SAMPLE }.sortedWith(compareBy<Speed> { it.averageMs }.thenBy { it.name })
