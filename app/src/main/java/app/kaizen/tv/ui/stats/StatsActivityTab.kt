package app.kaizen.tv.ui.stats

import app.kaizen.tv.ui.theme.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import app.kaizen.commons.KaizenProgress
import app.kaizen.commons.runCatchingCoop
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kaizen.domain.Library
import app.kaizen.domain.SeriesStatus
import app.kaizen.domain.SeriesStatuses
import app.kaizen.domain.TasteProfile
import app.kaizen.domain.UserStats
import app.kaizen.domain.WatchInsights
import app.kaizen.domain.WatchedSeries
import app.kaizen.home.TasteRepository
import app.kaizen.search.SearchGenres
import app.kaizen.source.AnilistFicha
import app.kaizen.source.seriesIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.kaizen.tv.ui.*

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ActivityTab(stats: Loadable<UserStats>, insights: WatchInsights?) {
    // null mientras se calcula; si falla, perfil vacío.
    val taste = rememberLoadable { runCatchingCoop { TasteRepository.snapshot().profile }.getOrNull() ?: TasteProfile.EMPTY }.valueOrNull
    val current = when (stats) {
        Loadable.Loading -> return StatsLoading()
        is Loadable.Failed -> return StatsFailed(stats.error)
        is Loadable.Ready -> stats.value
    }
    // Cuántas series hay en cada estado (las unidas de varias fuentes cuentan una vez); «Ninguna» no se cuenta.
    val statusMap by SeriesStatuses.all.collectAsStateWithLifecycle()
    val ledger by app.kaizen.source.SeriesLedger.version.collectAsStateWithLifecycle()
    val statuses = remember(statusMap, ledger) {
        SeriesStatuses.distinctSeries(statusMap.values).groupingBy { SeriesStatus.of(it.status) }.eachCount()
            .filterKeys { it != SeriesStatus.NONE }.toList().sortedByDescending { it.second }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ContentPaddingHorizontal, end = ContentPaddingHorizontal, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { Block("Resumen") { Summary(current, insights) } }
        item {
            Block("Tus estilos") {
                val profile = taste
                when {
                    profile == null -> Note("Calculando tus estilos a partir de tus favoritos y lo que has visto…")
                    profile.isEmpty -> Note("Aún no hay datos: marca favoritos o mira algún capítulo.")
                    else -> {
                        val top = profile.top(RADAR_GENRES)
                        val max = top.maxOf { it.series }.coerceAtLeast(1)
                        // El radar a la izquierda y, a la derecha, los mismos géneros con su número de series (el radar solo enseña la forma).
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (top.size >= 3) RadarChart(top.map { SearchGenres.nameOf(it.slug) to it.series / max.toFloat() }, Modifier.weight(1.1f))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                top.forEach { Bar(SearchGenres.nameOf(it.slug), it.series / max.toFloat(), "${it.series}", valueWidth = 40.dp, labelWidth = 130.dp) }
                                Note("Series de cada género entre tus favoritas y las que más ves.")
                            }
                        }
                    }
                }
            }
        }
        item {
            Block("Estudios que más ves") {
                val data = insights
                when {
                    data == null -> Note("Calculando…")
                    data.studios.isEmpty() -> Note("Aún no se conoce el estudio de tus series: sale de su ficha de AniList, que se guarda al emparejarla.")
                    else -> {
                        val max = data.studios.maxOf { it.chapters }.coerceAtLeast(1)
                        data.studios.forEach { Bar(it.name, it.chapters / max.toFloat(), "${it.chapters} cap. · ${it.series} ${if (it.series == 1) "serie" else "series"}", valueWidth = 170.dp) }
                        Note("Conocido en ${data.withStudio} de ${data.total} series vistas.")
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Block("Formato", Modifier.weight(1f)) {
                    val formats = insights?.formats.orEmpty().filter { it.first != "Sin datos" }
                    if (formats.isNotEmpty()) DonutChart(formats.mapIndexed { i, (name, chapters) -> Triple(name, chapters.toFloat(), ChartPalette[i % ChartPalette.size]) }, ringSize = BIG_DONUT)
                    else Note(if (insights == null) "Calculando…" else "Aún no se conoce el formato de tus series.")
                }
                Block("Estado de tus series", Modifier.weight(1f)) {
                    if (statuses.isNotEmpty()) DonutChart(statuses.map { (status, count) -> Triple(status.label, count.toFloat(), Color(status.color)) }, ringSize = BIG_DONUT)
                    else Note("Aún no has puesto estado a ninguna serie.")
                }
            }
        }
    }
}

/** Cuatro cifras: lo esencial; el resto (últimos 7 y 30 días, fecha del primer capítulo…) no aporta. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Summary(stats: UserStats, insights: WatchInsights?) {
    // Las cinco en una fila, con el mismo ancho y la misma altura (antes, a 190 dp fijos la última caía a una segunda fila).
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(stats.chapters.toString(), "capítulos vistos", Modifier.weight(1f))
        Tile(stats.series.toString(), "series vistas", Modifier.weight(1f))
        // Con la duración real de cada serie cuando se conoce (su ficha de AniList); si no, 24 min por capítulo.
        Tile("≈ ${insights?.hours ?: stats.estimatedHours} h", "viendo", Modifier.weight(1f))
        Tile(stats.currentStreak.toString(), if (stats.currentStreak == 1) "día seguido" else "días seguidos", Modifier.weight(1f))
        Tile(stats.bestStreak.toString(), "mejor racha (días)", Modifier.weight(1f))
    }
}

internal fun loadStats(): UserStats {
    return UserStats.compute(
        history = Library.historyNow(),
        // Una serie unida de varias fuentes cuenta una vez, como en la lista de Favoritos.
        favorites = Library.favoritesNow().distinctBy { app.kaizen.source.seriesKeyOf(it.source, it.slug) }.size,
        inProgress = KaizenProgress.inProgressCount(),
        now = System.currentTimeMillis()
    )
}

/** Estudio, año, formato y duración de cada serie vista, de su ficha de AniList guardada (solo lectura local, sin red). */
internal suspend fun loadInsights(): WatchInsights = withContext(Dispatchers.IO) {
    val series = Library.historyNow().groupBy { seriesIdentity(it.name, it.source, it.slug) }.map { (_, chapters) ->
        val latest = chapters.maxBy { it.date }
        val ficha = AnilistFicha.of(latest.source, latest.slug)
        WatchedSeries(chapters.size, ficha?.estudio, ficha?.anio, ficha?.formato, ficha?.duracion)
    }
    WatchInsights.compute(series)
}

private const val RADAR_GENRES = 6
private val BIG_DONUT = 190.dp
