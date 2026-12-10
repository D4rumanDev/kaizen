package app.kaizen.domain

import app.kaizen.domain.ConnectionStats.Kind
import app.kaizen.domain.ConnectionStats.Row
import app.kaizen.domain.ConnectionStats.Total

/** Días recientes (contando hoy) que cuentan para decir que algo falla ahora, y el límite inferior del porcentaje de fallos ([Total.likelyFailRate]) desde el que se le da por caído. */
internal const val RECENT_DAYS = 3
internal const val FAILING_FROM = 0.5f

/**
 * Si [name] ([kind]) está fallando ahora: en los últimos [RECENT_DAYS] días tiene al menos [MIN_SAMPLE] intentos y lo que se puede afirmar de su porcentaje de fallos llega a
 * [FAILING_FROM] (tres fallos seguidos bastan; dos de tres no). Un fallo suelto o un servidor sin historia no cuentan.
 */
fun ConnectionStats.isFailing(rows: List<Row>, kind: Kind, name: String, today: Long): Boolean {
    val recent = rows.filter { it.kind == kind && it.name == name && it.day > today - RECENT_DAYS }.totalOf(name)
    return recent.total >= MIN_SAMPLE && recent.likelyFailRate >= FAILING_FROM
}

/** Lo mismo que [isFailing] con las estadísticas de ahora: se leen una vez y sirven para varios nombres. */
fun ConnectionStats.failingNow(kind: Kind): (String) -> Boolean {
    val rows = rows()
    val today = dayOf(clock())
    return { name -> isFailing(rows, kind, name, today) }
}

/**
 * [items] por salud, estable: primero los que [isFirst] marca (el recordado o el elegido en Ajustes: no se bajan aunque fallen), luego los que no fallan, de los que menos
 * fallan a los que más (por toda la historia), y al final los que fallan ahora ([isFailing]). Los que no tienen historia se quedan donde estaban entre los sanos.
 */
fun <T> ConnectionStats.healthOrder(rows: List<Row>, kind: Kind, today: Long, items: List<T>, nameOf: (T) -> String, isFirst: (T) -> Boolean = { false }): List<T> {
    // Agrupadas una vez: cada nombre solo recorre sus filas.
    val byName = rows.filter { it.kind == kind }.groupBy { it.name }
    val rate = byName.mapValues { (name, group) -> group.totalOf(name).likelyFailRate }
    val failing = items.map(nameOf).distinct().filter { isFailing(byName[it].orEmpty(), kind, it, today) }.toSet()
    return items.sortedWith(compareBy<T>({ if (isFirst(it)) 0 else if (nameOf(it) in failing) 2 else 1 }, { rate[nameOf(it)] ?: 0f }))
}

/** [healthOrder] con las estadísticas de ahora. */
fun <T> ConnectionStats.healthOrder(kind: Kind, items: List<T>, nameOf: (T) -> String, isFirst: (T) -> Boolean = { false }): List<T> =
    healthOrder(rows(), kind, dayOf(clock()), items, nameOf, isFirst)
