package app.kaizen.tv.ui.stats

import app.kaizen.domain.causes
import app.kaizen.domain.mainCause
import app.kaizen.domain.perDay
import app.kaizen.domain.perWeekday
import app.kaizen.domain.ranked
import app.kaizen.tv.ui.theme.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import app.kaizen.domain.ConnectionStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import app.kaizen.tv.ui.*

private class ConnectionReport(val rows: List<ConnectionStats.Row>, val errors: List<ConnectionStats.ErrorRow>, val today: Long)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ConnectionTab() {
    val report = rememberLoadable { ConnectionReport(ConnectionStats.rows(), ConnectionStats.errorRows(), ConnectionStats.dayOf(System.currentTimeMillis())) }
    val data = when (report) {
        Loadable.Loading -> return StatsLoading()
        is Loadable.Failed -> return StatsFailed(report.error)
        is Loadable.Ready -> report.value
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Block("Cómo se cuenta") {
                Note("Cada vez que la app pide algo a una fuente, o abre un servidor de vídeo, se anota si funcionó o falló, con su día. Los porcentajes son fallos sobre el total de intentos, " +
                    "y los que tienen muy pocos intentos van al final. Se guardan ${ConnectionStats.keepDays} días. Un servidor que falla se cuenta contra el servidor (todas las fuentes juntas) y, " +
                    "aparte, contra la fuente que lo ofreció (en «Enlaces de cada fuente»); no contra la web de la fuente, que se mide por sus propias peticiones.")
            }
        }
        connectionSection(data, ConnectionStats.Kind.SOURCE, "Fuentes", "las webs de capítulos y fichas")
        connectionSection(data, ConnectionStats.Kind.SERVER, "Servidores", "los alojadores del vídeo")
        connectionSection(data, ConnectionStats.Kind.LINK, "Enlaces de cada fuente", "los servidores que ofrece cada fuente")
    }
}

/** Una sección de la pestaña Conexión: la evolución de los últimos días (Configuración › Servidores y red), los fallos por día de la semana y quién falla más. */
@OptIn(ExperimentalTvMaterial3Api::class)
private fun androidx.compose.foundation.lazy.LazyListScope.connectionSection(report: ConnectionReport, kind: ConnectionStats.Kind, title: String, what: String) {
    val chartDays = app.kaizen.commons.Tuning.chartDays()
    val rows = report.rows.filter { it.kind == kind }
    item {
        Block("$title · últimos $chartDays días") {
            if (rows.isEmpty()) {
                Note("Aún no hay intentos registrados de $what: se cuentan desde esta versión.")
                return@Block
            }
            val days = ConnectionStats.perDay(report.rows, kind, report.today, chartDays)
            val attempts = days.sumOf { it.total }
            val fails = days.sumOf { it.fail }
            Text(
                "$fails ${if (fails == 1) "fallo" else "fallos"} de $attempts intentos" + if (attempts > 0) " (${(fails * 100f / attempts).roundToInt()} %)" else "",
                color = Color.White, fontSize = Text16, fontWeight = FontWeight.Medium
            )
            AreaChart(days.map { it.fail.toFloat() }, dayLabel(days.first().day), "hoy")
            val worst = days.filter { it.fail > 0 }.maxByOrNull { it.fail }
            if (worst != null) Note("El día con más fallos: ${dayLabel(worst.day)} (${worst.fail} de ${worst.total} intentos).")
        }
    }
    item {
        Block("$title · tipos de error") {
            val causes = ConnectionStats.causes(report.errors, kind)
            val total = causes.sumOf { it.second }
            if (causes.isEmpty()) {
                Note("Aún no hay fallos con su tipo registrado: saldrán aquí en cuanto haya alguno.")
            }
            causes.forEach { (cause, count) ->
                Bar("${cause.tag} ${cause.label}", count / total.toFloat(), "$count · ${(count * 100f / total).roundToInt()} %", FailureRed, valueWidth = 110.dp, labelWidth = 250.dp)
            }
        }
    }
    if (rows.isEmpty()) return
    item {
        Block("$title · fallos por día de la semana") {
            val weekdays = ConnectionStats.perWeekday(rows, kind)
            // Al entero que se enseña: un 0,3 % se leería «0 %» con su columna pintada, y ahora no la tiene.
            val rates = weekdays.map { if (it.total > 0) (it.failRate * 100f).roundToInt().toFloat() else 0f }
            val worst = weekdays.indices.filter { weekdays[it].total >= ConnectionStats.MIN_WEEKDAY_SAMPLE && weekdays[it].fail > 0 && rates[it] > 0f }.maxByOrNull { rates[it] }
            ColumnChart(weekdays.mapIndexed { i, day -> day.name.take(3) to rates[i] }, highlight = worst, valueLabel = { "${it.roundToInt()} %" })
            Note(
                if (worst != null) "Se falla más los ${weekdays[worst].name}: ${rates[worst].roundToInt()} % de ${weekdays[worst].total} intentos. Porcentaje de intentos que fallaron cada día de la semana."
                else "Porcentaje de intentos que fallaron cada día de la semana. Aún no hay base para señalar un día."
            )
        }
    }
    item {
        Block("$title · los que más fallan") {
            val ranked = ConnectionStats.ranked(rows, kind).take(RANKED_SHOWN)
            ranked.forEach { total ->
                val color = if (total.total < ConnectionStats.MIN_SAMPLE) FailureRed.copy(alpha = 0.4f) else FailureRed
                val worstDay = total.worstWeekday?.let { " · ${ConnectionStats.WEEKDAYS[it].take(3)}" }.orEmpty()
                Bar(total.name, total.failRate, "${(total.failRate * 100).roundToInt()} % (${total.fail}/${total.total})$worstDay", color, valueWidth = 190.dp)
                ConnectionStats.mainCause(report.errors, kind, total.name)?.let { Text("Causa más frecuente: ${it.label}", color = White70, fontSize = Text13, modifier = Modifier.padding(start = 202.dp)) }
            }
            Note("Barra completa = todos los intentos fallaron. Entre paréntesis: fallos y total de intentos; a la derecha, su peor día de la semana.")
        }
    }
}

/** «12 nov» para el día [day] (días desde 1970 en la zona del usuario: se formatea en UTC para no volver a desplazarlo). */
private fun dayLabel(day: Long): String =
    SimpleDateFormat("d MMM", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(day * 86_400_000L))

private const val RANKED_SHOWN = 8
