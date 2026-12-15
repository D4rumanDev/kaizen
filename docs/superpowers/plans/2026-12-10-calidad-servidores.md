# Calidad por fuente y servidor — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (o subagent-driven-development). Los pasos usan casillas (`- [ ]`).

**Goal:** medir la calidad de cada pareja fuente + servidor, mostrarla en Estadísticas y usarla para elegir servidor automáticamente.

**Architecture:** un fichero `.kt` por funcionalidad (pedido por el usuario). Primero se divide el código que toca este cambio; después, cada pieza nueva nace en su fichero.

**Tech Stack:** Kotlin, Compose for TV, Media3, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-10-calidad-servidores-design.md`

Rutas relativas a `app/src/main/java/app/kaizen/` y `app/src/test/java/app/kaizen/`.

## Global Constraints
- **Un `.kt` por funcionalidad.** No se añade una funcionalidad nueva a un fichero que ya hace otra cosa.
- Cuenta una reproducción solo con primer fotograma y ≥ 60 s reproduciendo (no la posición del vídeo).
- «Con cortes»: `rebuffers >= 2` o `rebufferMs >= 10_000`.
- Ventana de elección: 14 días. «Va bien»: cortes en menos de la mitad.
- Exploración si la mejor que va bien tiene menos de 1080.
- La elección automática solo actúa cuando `ServerChoice.useRemembered()` (respeta el ajuste `autoServer`).
- Compilar y probar: `./gradlew --no-daemon :app:testDebugUnitTest :app:assembleTv` (en BEE; AORUS no tiene JDK ni SDK).
- Todo navegable con D-pad. Sin dependencias nuevas.
- Se ejecuta en BEE. Un commit local por paso en verde; sin push ni instalación en la TV salvo que el usuario lo pida.
- Antes de la Task 0: cerrar los pendientes del relevo `handoffs/2026-12-10-kaizen-badges-y-smb` (compilar, probar y sus tres commits).

## Review Focus
- `WebServer`, Mega o reproductor externo nunca generan muestras: no se exploran, o se elegirían siempre.
- Pausa larga, salto o reanudar en el minuto 20 no deben contar como tiempo visto ni como corte.
- Sin ningún dato, el comportamiento es el de hoy (recordado o lista).
- Resolución 0 (desconocida): no se guarda.
- Nombres de calidad sin número («HD», «Default»): se pregunta como hoy.

---

### Task 0: Dividir por funcionalidad (sin cambiar el comportamiento)

Solo se mueve código. Un commit por fichero origen, con pruebas y `assembleTv` en verde. Las claves guardadas en preferencias y los `Cause.code` no cambian.

| Origen | Destino | Contenido |
|---|---|---|
| `domain/ConnectionStats.kt` | `domain/ErrorCatalog.kt` | `Cause`, `Origin`, `CONNECTION_CAUSES` |
| | `domain/ErrorCauses.kt` | `causeOf`, `causeOfHttp`, `causeOfPlayback` |
| | `domain/Diagnosis.kt` | `Diagnosis`, `diagnose` |
| | `domain/ConnectionHealth.kt` | `isFailing`, `failingNow`, `healthOrder` |
| | `domain/ConnectionReports.kt` | `perDay`, `perWeekday`, `ranked`, `causes`, `mainCause`, `speeds` |
| | `domain/ConnectionStats.kt` (queda) | filas, guardar, leer, caducar |
| `tv/TVServersFactory.kt` | `tv/servers/ServerFetcher.kt` | consulta de fuentes (`fetchSources`, `loadSourceServers`) |
| | `tv/servers/ServerChecker.kt` | rotos, en pausa y comprobación de la lista |
| | `tv/servers/ServerPrompts.kt` | diálogos de servidor y de calidad |
| | `tv/servers/ServerAttempts.kt` | `track`, `record` de intentos |
| | `tv/servers/PlayerLauncher.kt` | intents del reproductor interno y externo |
| | `tv/TVServersFactory.kt` (queda) | orquestar la petición |
| `tv/ui/StatsPage.kt` | `tv/ui/stats/StatsActivityTab.kt` | «Tu actividad» |
| | `tv/ui/stats/StatsConnectionTab.kt` | «Conexión» |
| | `tv/ui/stats/StatsComponents.kt` | `Block`, `Bar`, `Note`, `Tile`, cargando y error (`internal`) |
| | `tv/ui/StatsPage.kt` (queda) | pestañas |

- [ ] `ConnectionStats.kt`: dividir y actualizar los imports que marque el compilador.
- [ ] `TVServersFactory.kt`: dividir; cada pieza recibe por constructor solo lo que usa.
- [ ] `StatsPage.kt`: dividir y quitar el KDoc descolocado sobre `StatsFailed`.
- [ ] `./gradlew --no-daemon :app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL.

### Task 1: Muestras y orden (puro)

**Files:** Create `domain/QualityStats.kt`, `domain/ServerQuality.kt` · Modify `domain/ConnectionStats.kt` (`write` y `scan` pasan a `internal`) · Test `domain/QualityStatsTest.kt`, `domain/ServerQualityTest.kt`

**Interfaces — Produces:**
- `QualityStats.record(source: String, server: String, height: Int, kbps: Long, stalled: Boolean)`
- `QualityStats.Row(day: Long, source: String, server: String, count: Int, sumHeight: Long, sumKbps: Long, stalls: Int)` y `QualityStats.rows(): List<Row>`
- Clave `Q|día|fuente|servidor`, valor `count;sumHeight;sumKbps;stalls` en el mismo almacén (así `prune` y `reset` ya la cubren)
- `ServerQuality.Pair(source: String, server: String)`
- `ServerQuality.Summary(pair, count: Int, height: Int, kbps: Long, stalls: Int)` con `val good = stalls * 2 < count`
- `ServerQuality.summaries(rows, today: Long, days: Int = 14): List<Summary>` — ordenado: `good` primero, luego alto desc, kbps desc
- `ServerQuality.Candidate<T>(item: T, pair: Pair, explorable: Boolean, failing: Boolean)`
- `ServerQuality.order(candidates: List<Candidate<T>>, summaries: List<Summary>, preferred: String?, remembered: String?): List<Candidate<T>>`
- `ServerQuality.pick(candidates, summaries, preferred, remembered): Candidate<T>?` — null = mostrar la lista

Reglas de `order` (estable; entrada ya en orden de salud): preferido de Ajustes (por nombre de servidor) → buenas (alto desc, recordado, kbps desc) → sin datos (recordado primero) → con cortes → `failing`. Si hay buenas y la mejor es < 1080, las sin datos y `explorable` van delante de las buenas.

Reglas de `pick`: el preferido si está; si hay alguna buena, el primero de `order`; si no hay buenas, el candidato llamado `remembered` salvo que tenga cortes o esté `failing`; si no, null.

- [ ] **Step 1: pruebas que fallan** (helpers `s(server, height, stalls=0, count=2)` y `c(server, explorable=true, failing=false)` con fuente «F»):

```kotlin
@Test fun mejorResolucionSinCortesGanaAlRecordado() =
    assertEquals("B", pick(listOf(c("A"), c("B")), listOf(s("A", 720), s("B", 1080)), null, "A")!!.item)

@Test fun conCortesBajaDePuesto() =
    assertEquals(listOf("A", "N", "B"), order(listOf(c("B"), c("N"), c("A")), listOf(s("A", 1080), s("B", 1080, stalls = 1)), null, null).map { it.item })

@Test fun exploraSiLaMejorNoLlegaA1080() =
    assertEquals("N", pick(listOf(c("A"), c("N")), listOf(s("A", 720)), null, "A")!!.item)

@Test fun noExploraLoNoExplorable() =
    assertEquals("A", pick(listOf(c("A"), c("W", explorable = false)), listOf(s("A", 720)), null, null)!!.item)

@Test fun sinDatosComoHoy() {
    assertEquals("B", pick(listOf(c("A"), c("B")), emptyList(), null, "B")!!.item)
    assertNull(pick(listOf(c("A"), c("B")), emptyList(), null, null))
}

@Test fun elPreferidoDeAjustesManda() =
    assertEquals("A", pick(listOf(c("A"), c("B")), listOf(s("B", 1080)), "A", null)!!.item)

@Test fun soloCuentanLos14Dias() =
    assertTrue(summaries(listOf(QualityStats.Row(80, "F", "A", 1, 1080, 5000, 0)), today = 100).isEmpty())
```
  En `QualityStatsTest` (almacén en memoria, como `ConnectionStatsTest`): dos `record` del mismo par dan `count == 2`; `height = 0` no guarda; `ConnectionStats.rows()` no cambia.
- [ ] **Step 2:** `./gradlew --no-daemon :app:testDebugUnitTest --tests '*Quality*'` → FAIL (no existe).
- [ ] **Step 3:** implementar.
- [ ] **Step 4:** repetir → PASS.

### Task 2: Anotar al cerrar la reproducción

**Files:** Create `tv/exoplayer/QualityRecorder.kt` · Modify `tv/exoplayer/PlaybackDebugInfo.kt` (exponer `session` como `internal` de solo lectura), `tv/exoplayer/PlaybackController.kt`

**Interfaces — Consumes:** `QualityStats.record`. **Produces:** `class QualityRecorder : AnalyticsListener` con `fun close(video: Video?, session: PlaybackSession, height: Int)`.

- [ ] `QualityRecorder` acumula el tiempo reproduciendo (`onIsPlayingChanged`) y la última velocidad (`onBandwidthEstimate`); `close` los reinicia.
- [ ] `close` anota si `session.startupMs >= 0`, tiempo ≥ 60 000 ms y `video.serverName`/`linkSource` no vacíos.
- [ ] `PlaybackController`: añadirlo como listener y llamar `close` en `releasePlayer` antes de `debugInfo.closeSession` y de `release()`, con `exo.videoSize.height`.
- [ ] Compilar → BUILD SUCCESSFUL.

### Task 3: Elección automática

**Files:** Create `tv/servers/ServerSelector.kt` · Modify `tv/TVServersFactory.kt`, `tv/servers/ServerFetcher.kt`, `tv/servers/ServerChecker.kt`, `tv/servers/ServerPrompts.kt`, `tv/ServerMemory.kt` · Test `tv/servers/QualityOptionTest.kt`

**Interfaces — Consumes:** `ServerQuality.order/pick/summaries`. **Produces:** en `ServerSelector.kt`, candidatos, orden, `wanted` y `internal fun bestOption(names: List<String?>): Int?` — índice del mayor `(\d{3,4})p`; null si ninguno lo trae.

- [ ] Prueba: `bestOption(listOf("360p","1080p","720p")) == 1`; `bestOption(listOf("HD", null)) == null`. Verla fallar, implementar, verla pasar.
- [ ] Candidatos: `pair = (fuente del servidor, server.name)`; `explorable = KaizenSettings.useInternalPlayer && server !is WebServer && el nombre no contiene "mega"`; `failing = failingNow(SERVER)`; `preferred = KaizenSettings.preferredServer`; `remembered = ServerMemory.preferredName(name)`.
- [ ] Sustituir las llamadas a `ServerMemory.sortPreferredFirst` por `healthOrder` + `ServerQuality.order`; borrar `sortPreferredFirst` y `preferredIndex`, que quedan sin uso.
- [ ] Donde hoy se usa `preferredIndex`, usar `ServerQuality.pick` (misma guarda `!rememberedTried && choice.useRemembered()`).
- [ ] `wanted` pasa a `((ServerQuality.Pair) -> Boolean)?`: preferido de Ajustes por nombre; si no, la pareja de la mejor `Summary` buena si es ≥ 1080; si hay buenas < 1080, null (consultar todas); sin buenas, `ServerMemory.preferredName` como hoy.
- [ ] Diálogo de calidad: con `choice.useRemembered()` y `bestOption(...) != null`, usar esa opción sin preguntar.
- [ ] Tests y compilación → PASS.

### Task 4: Pestaña «Calidad»

**Files:** Create `tv/ui/stats/StatsQualityTab.kt` · Modify `tv/ui/StatsPage.kt`, `docs/wiki/log.md`

**Interfaces — Consumes:** `QualityStats.rows()`, `ServerQuality.summaries(rows, today, days = ConnectionStats.keepDays)`.

- [ ] Tercera pestaña «Calidad», usando `rememberLoadable` y las piezas de `StatsComponents.kt` (`Block` ya es enfocable).
- [ ] Bloque «De mejor a peor»: etiqueta `fuente · servidor`, barra `height / 1080f`, valor `1080p · 8,2 Mbps · cortes 1 de 12`.
- [ ] Bloques «Por fuente» y «Por servidor»: mismas cifras agregando por cada campo.
- [ ] Sin datos: `Note("Aún no hay datos: se anotan al ver al menos un minuto de un capítulo.")`.
- [ ] Nota fija: la elección automática mira solo los últimos 14 días.
- [ ] Entrada en `docs/wiki/log.md`.
- [ ] `./gradlew --no-daemon :app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL.
- [ ] En la TV (solo si el usuario pide instalar): la pestaña se recorre con el mando y tras ver >1 min aparece la pareja.

### Task 5: Optimizar

Con las pruebas en verde antes y después de cada punto, y un commit por punto.

- [ ] Una sola lectura de `ConnectionStats.rows()` por elección de servidor: hoy `preferredName` (vía `failingNow`) y `healthOrder` la leen por separado, varias veces por petición.
- [ ] `healthOrder`: agrupar las filas por nombre una vez, en lugar de que `isFailing` las recorra enteras por cada elemento.
- [ ] `videoservers/Server.kt`, `check`: hoy construye los 30 servidores por cada enlace; crear de uno en uno hasta el que valide.
- [ ] `/ponytail-review` sobre el diff y aplicar lo que reduzca código sin volver a juntar funcionalidades.
- [ ] Anotar en `docs/wiki/log.md` lo cambiado y lo visto fuera de alcance (p. ej. `PlaybackController.kt`, que supera las 1100 líneas), sin hacerlo.
- [ ] Actualizar `docs/CODEBASE-MAP.md` con los ficheros nuevos.
- [ ] `./gradlew --no-daemon :app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL.
