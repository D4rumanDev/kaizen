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

**Estado:** fases 1 y 2 aplicadas y verificadas; fase 3 queda condicionada a mediciones. No cambia criterios de AniList, recomendaciones, orden de fuentes ni datos guardados.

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

**Punto actual:** `Series.similar` ejecuta en paralelo una consulta `LIKE` por género; cada una tiene `LIMIT 150`, y luego se exige coincidencia exacta del slug de género en Kotlin. Una consulta unificada con un único límite podría cambiar qué candidatos entran.

**Primero medir:** la auditoría SQL detectó ordenamiento temporal en `findByGenrePattern`, pero no dio tiempos de dispositivo ni lecturas comparables. No añadir un índice para `LIKE '%…%'`: ese patrón normalmente no puede aprovechar un índice B-tree convencional.

**Solo si el coste es material:** diseñar una consulta común que preserve hasta 150 candidatos por género (no 150 globales), exclusión de `aid`, orden por `rateStars` y el filtro exacto actual. Comparar IDs y orden con la implementación vigente en fixtures reales. Si no se puede conservar exactamente, no sustituirla sin decidir primero el cambio de producto.

**Aceptación:** misma unión de candidatos por género y mismo resultado final; menos tiempo o lecturas medidos en dispositivo. No aumentar el paralelismo actual como sustituto de una consulta mejor.

## Fase 4: revisar y cerrar

- **Arranque de referencia (APK anterior, Shield):** `node tools/bench.js start --runs 5 --idle 60`; mediana 1.515 ms, mínimo 1.379 ms, máximo 2.057 ms; CPU pico mediana 292 %, 30 s por encima del 50 % y reposo a 50 s. La primera pasada informó `NaN`; los extremos corresponden a las cuatro muestras válidas. Aún falta repetir sobre el APK nuevo y medir barrido AniList y páginas del catálogo.
- **Arranque (APK nuevo, misma Shield/herramienta):** mediana 1.464 ms (1.357–1.696 ms), CPU pico mediana 101 %, 15 s por encima del 50 % y reposo a 20 s. Frente a la referencia, arranque −3 %, CPU pico −65 % y tiempo hasta reposo −60 %. Son mediciones de arranque, con variación notable y solo una referencia; no prueban una mejora causada por cambios del catálogo/barrido. La pantalla en Shield arrancó sin FATAL ni ANR.
- Suite `:app:testDebugUnitTest` y compilación `:app:assembleTv`: correctas tras ambas fases.
- Ejecutar `python tools/audit/code_graph.py dead`, `unused` y `dups` sobre el lote. Resolver solo hallazgos introducidos o confirmados; no aplicar borrados automáticos sin inspección.
- Buscar referencias de cada función reemplazada y borrar el código anterior, imports y comentarios obsoletos. Actualizar `docs/CODEBASE-MAP.md` solo si cambian responsabilidades o ubicación; registrar medidas y decisiones en `docs/wiki/log.md`.
- Instalar o publicar únicamente con orden expresa y seguir el flujo de `tools/ship.js` para publicación.

## Orden y alcance

1. Concurrencia del barrido aplicada; confirmar tiempo y llamadas durante un barrido comparable.
2. N+1 del catálogo paginado eliminado mediante carga por lotes.
3. Medir «series parecidas»; refactor solo si preserva resultados y demuestra mejora.
4. Verificación visual con mando pendiente; arranque medido antes y después.

Fuera de alcance: cambiar pesos o criterios de AniList, alterar recomendaciones, lanzar peticiones sin límites, añadir una caché duplicada a las existentes, reescribir todo el repositorio en corrutinas o hacer micro-optimizaciones sin medición.
