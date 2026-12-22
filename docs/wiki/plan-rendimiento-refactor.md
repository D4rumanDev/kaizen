---
title: Plan: rendimiento y refactor de consultas y tareas
type: plan
tags:
  - kaizen
  - rendimiento
  - refactor
updated: 2026-12-21
---

# Plan: rendimiento y refactor de consultas y tareas

**Estado:** fases 1, 2 y 4 aplicadas; la fase 3 y el filtrado de Recientes (fase 5) requieren medir antes de cambiar código. No cambia criterios de AniList, recomendaciones, orden de fuentes ni datos guardados.

## Objetivo

Reducir el tiempo de respuesta y el trabajo repetido en Android TV sin aumentar la presión sobre las webs ni crear implementaciones paralelas. El trabajo se mueve a corrutinas solo cuando las operaciones son independientes y existe un límite claro de concurrencia.

## Reglas para no duplicar ni dejar código huérfano

1. Reutilizar `FichaConsults` para consultas a fichas, `AnilistReview.candidate` para AniList, `CoverMatch` para carátulas y `CatalogDao` para lecturas del catálogo. No crear un segundo caché, cliente, puerta de concurrencia o camino de comparación.
2. Mantener el orden y los filtros observables. El paralelismo no debe cambiar qué fichas se consultan, cuándo se llama a AniList, qué fuente se elige ni qué series se recomiendan.
3. Cada fase debe sustituir sus llamadas antiguas. Antes de retirar una función, buscar todos sus llamadores; eliminarla solo si no queda ninguno. No dejar adaptadores, cachés ni telemetría que nadie use.
4. Las corrutinas hijas deben vivir en `coroutineScope`, propagar cancelación y limitar concurrencia. No usar `GlobalScope`, tareas desligadas de la pantalla ni concurrencia sin tope.
5. Si una medida no demuestra una mejora reproducible o cambia resultados, conservar la implementación y anotar el resultado; no añadir una segunda ruta «optimizada».

## Fase 0: fijar una línea base

Antes de cada cambio, medir en el mismo APK o commit:

- **Arranque y uso de CPU:** `node tools/bench.js start --runs 5 --idle 60`; guardar mediana y rango junto con la versión instalada.
- **Navegación por catálogo:** medir el tiempo de cargar una página y contar las lecturas `CatalogDao.links` por página. Repetir con páginas de tamaño normal y con varias fuentes activas.
- **Orden por nota/año:** contar fichas visibles sin datos en la tarjeta, consultas actuales, duración total y tamaño de la lista; comparar orden y empates.
- **Recientes:** medir elementos filtrados/ordenados y fotogramas lentos al cambiar el criterio o actualizar el historial. No mover cálculo a otro dispatcher solo por suposición.
- **Barrido de AniList:** ejecutar el conteo sin aplicar decisiones y registrar tiempo total, fichas procesadas y llamadas web/AniList con `node tools/tv.js calls` y los registros `AniList`.
- **Series parecidas:** anotar cuántos géneros tiene la ficha, duración de cada `findByGenrePattern` y tamaño de `SourceFicha`; inspeccionar el plan SQL antes de introducir índices.

No añadir contadores permanentes si el dato ya existe en `DebugLog`, `RequestCounter`, `tv.js calls` o las herramientas de auditoría. Si falta una medida, instrumentarla durante la fase correspondiente y retirar la instrumentación temporal al cerrar.

## Fase 1: solapar trabajo independiente en el barrido de AniList

**Punto actual:** `AnilistAutoRunner.evaluate` (`source/AnilistAutoReview.kt`) espera en secuencia a `Catalog.pickOfFicha`, `collectFacts`, AniList y `collectLinked`. La pantalla ya carga varias de esas piezas en paralelo; el barrido por ADB no.

**Cambio propuesto:**

1. En una primera tanda, iniciar a la vez la lectura local `Catalog.pickOfFicha` y `AnilistAutoReview.collectFacts`.
2. Si no llegan datos de ninguna fuente, devolver `NO_DATA` como ahora y no pedir AniList.
3. Si hay datos, iniciar en paralelo `AnilistReview.candidate` y `AnilistAutoReview.collectLinked`.
4. Esperar ambas antes de formar las referencias y llamar una vez a `measureCover`. Mantener su límite total, caché y semáforo existentes.

**Límites:** `collectFacts` sigue usando `FichaConsults` y su límite actual; no se aumenta el número de fichas ni se adelanta una petición a AniList cuando no hay datos web. No paralelizar series distintas del barrido en esta fase.

**Aplicación:** `parallelPair` inicia en el mismo `coroutineScope` las lecturas locales y de fichas; con `facts` vacío se mantiene el retorno temprano y no se llama a AniList. Con datos, candidato y enlaces existentes se reúnen en paralelo. Se conservan `FichaConsults`, `MAX_FACTS`, los límites de portada y una serie cada vez. Añadida prueba que comprueba el inicio concurrente; suite y compilación TV pasan. Falta comparar la duración del barrido y llamadas web/AniList con el mismo conjunto para confirmar la ganancia de extremo a extremo.

## Fase 2: quitar lecturas N+1 del catálogo paginado

**Punto actual:** resuelto. `Catalog.paged` ya no consulta enlaces por cada `CatalogEntry`.

**Aplicación:** `CatalogCardPagingSource` envuelve la fuente de Room y consulta `linksForKeys` una vez por página; agrupa los enlaces y los convierte en tarjetas con `cardOf`. `tolerantCards` reutiliza la conversión por lotes. La ruta `toCard` y su consulta por fila se retiraron. Hay pruebas de elección de fuente y empate base/latino; suite y compilación TV pasan.

**Invariantes:** misma prioridad de fuente activa; dentro de una fuente, el slug base sigue ganando a `-latino`, después se conserva el orden por slug; mismo `aid` derivado, nombre, nota, año, filtros y `SeriesDedupe`.

**Aceptación:** cumplida para carga por lotes y prioridad de fuente; Paging conserva claves y conteos de la fuente Room. Falta comparación visual con mando en Shield.

## Fase 3: revisar «series parecidas» sin alterar el conjunto candidato

**Punto actual:** `Series.similar` ejecuta una corrutina por género y una consulta `LIKE` por cada una; el fan-out depende del número de géneros y ahora no tiene semáforo explícito. Cada consulta tiene `LIMIT 150`, y luego se exige coincidencia exacta del slug de género en Kotlin. Una consulta unificada con un único límite podría cambiar qué candidatos entran.

**Primero medir:** la auditoría SQL detectó ordenamiento temporal en `findByGenrePattern`, pero no dio tiempos de dispositivo ni lecturas comparables. No añadir un índice para `LIKE '%…%'`: ese patrón normalmente no puede aprovechar un índice B-tree convencional.

**Solo si el coste es material:** diseñar una consulta común que preserve hasta 150 candidatos por género (no 150 globales), exclusión de `aid`, orden por `rateStars` y el filtro exacto actual. Comparar IDs y orden con la implementación vigente en fixtures reales. Si no se puede conservar exactamente, no sustituirla sin decidir primero el cambio de producto. Si la medición muestra presión por el fan-out actual, limitarlo con un semáforo estructurado y concurrencia pequeña; no aumentar el número de consultas en paralelo.

**Aceptación:** misma unión de candidatos por género y mismo resultado final; menos tiempo o lecturas medidos en dispositivo. No aumentar el paralelismo actual como sustituto de una consulta mejor.

## Fase 4: cargar en lote los datos para ordenar por nota y año

**Estado: aplicada (21-dic).** Antes, `rememberSorted` (`tv/ui/SortUi.kt`) llamaba a `Catalog.scoreAndYear(source, slug)` ficha a ficha, con varias consultas cada una. Ahora pide `Catalog.scoreAndYears` una vez por lote y rellena `extras`; `scoreAndYear` se retiró (sin llamadores). El mapeo (`scoreYearsFrom`) está cubierto por `CatalogCardMappingTest`; el troceo en lotes y la consulta no tienen prueba unitaria.

**Cambio aplicado:** añadir a `Catalog` una operación por lote que, para las fichas visibles, resuelva enlaces y devuelva nota/año por ficha en consultas acotadas (lotes bajo el límite de parámetros SQLite). Reutilizar `CatalogDao.linksOfFichas` y las entidades existentes donde encaje; no añadir caché paralela ni una segunda fuente de verdad. `rememberSorted` solicita el lote una vez y rellena el mismo mapa `extras`.

**Uso de corrutinas:** primero agrupar lecturas, porque una sola consulta acotada evita más trabajo que lanzar muchas consultas concurrentes. Si la forma del DAO impide el lote, usar concurrencia limitada dentro del `LaunchedEffect`, con cancelación al cambiar lista/criterio y sin una corrutina por tarjeta. No usar `GlobalScope`.

**Invariantes:** misma clave de ficha, semántica de null, orden estable de valores ausentes al final, reintento de datos que aún no existen en catálogo y respuesta a cambios de lista/fuente. `scoreAndYear` retirado; sin puente temporal.

**Aceptación:** una carga acotada por lote en vez de varias consultas por tarjeta; comparación de orden para nota/año en casos con dato, sin dato y fichas de varias fuentes; cancelación comprobada al cambiar de lista; medir una lista de tamaño real en Shield.

## Fase 5: medir filtrado y ordenación de Recientes fuera de composición

**Punto actual:** `SeenIndex` se construye en `Dispatchers.Default`, pero `recentsBySeen` y `rememberSorted` filtran/ordenan dentro de `remember` durante composición (`tv/ui/MainPages.kt`, `tv/ui/SortUi.kt`). La lista está acotada por la carga de Recientes; aún falta saber si ese trabajo causa fotogramas lentos.

**Primero medir:** registrar duración de filtro/ordenación y número de elementos con `dumpsys gfxinfo app.kaizen` durante cambios del historial y del criterio. Reutilizar `DebugLog`/trazas existentes si bastan; retirar instrumentación temporal al terminar.

**Solo si el coste es material:** mover el cálculo combinado a un flujo o estado derivado en `Dispatchers.Default`, con cancelación y resultados ligados a la lista, filtro, orden, favoritos y estados actuales. Sustituir `recentsBySeen`/`rememberSorted` para ese camino; no mantener el cálculo anterior como alternativa ni publicar resultados de entradas obsoletas.

**Aceptación:** mismos IDs y orden para todos los filtros/criterios; menos tiempo de composición o menos fotogramas lentos en el dispositivo; respuesta correcta al cambiar progreso, uniones y estados.

## Fase 6: revisar y cerrar

- **Arranque de referencia (APK anterior, Shield):** `node tools/bench.js start --runs 5 --idle 60`; mediana 1.515 ms, mínimo 1.379 ms, máximo 2.057 ms; CPU pico mediana 292 %, 30 s por encima del 50 % y reposo a 50 s. La primera pasada informó `NaN`; los extremos corresponden a las cuatro muestras válidas.
- **Arranque (APK nuevo, misma Shield/herramienta):** mediana 1.464 ms (1.357–1.696 ms), CPU pico mediana 101 %, 15 s por encima del 50 % y reposo a 20 s. Frente a la referencia, arranque −3 %, CPU pico −65 % y tiempo hasta reposo −60 %. Son mediciones de arranque, con variación notable y solo una referencia; no prueban una mejora causada por cambios del catálogo/barrido. La pantalla en Shield arrancó sin FATAL ni ANR.
- Suite `:app:testDebugUnitTest` y compilación `:app:assembleTv`: correctas tras ambas fases.
- Ejecutar `python tools/audit/code_graph.py dead`, `unused` y `dups` sobre el lote. Resolver solo hallazgos introducidos o confirmados; no aplicar borrados automáticos sin inspección.
- Buscar referencias de cada función reemplazada y borrar el código anterior, imports y comentarios obsoletos. Actualizar `docs/CODEBASE-MAP.md` solo si cambian responsabilidades o ubicación; registrar medidas y decisiones en `docs/wiki/log.md`.
- Instalar o publicar únicamente con orden expresa y seguir el flujo de `tools/ship.js` para publicación.

## Orden y alcance

1. Concurrencia del barrido aplicada; confirmar tiempo y llamadas durante un barrido comparable.
2. N+1 del catálogo paginado eliminado mediante carga por lotes.
3. Medir «series parecidas»; refactor solo si preserva resultados y demuestra mejora.
4. Hecho: consultas repetidas al ordenar por nota/año sustituidas por carga por lotes (falta medirlo en Shield).
5. Medir el filtrado/ordenación de Recientes; pasarlo a segundo plano solo si afecta al render.
6. Completar medición de catálogo/barrido, revisión visual con mando, auditoría de referencias y documentación.

Fuera de alcance: cambiar pesos o criterios de AniList, alterar recomendaciones, lanzar peticiones sin límites, añadir una caché duplicada a las existentes, reescribir todo el repositorio en corrutinas o hacer micro-optimizaciones sin medición.
