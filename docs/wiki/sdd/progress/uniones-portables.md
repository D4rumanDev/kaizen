---
title: Progreso - uniones portables
type: progress
timestamp: 2026-11-28T15:00:00Z
tags:
  - kaizen
  - sdd
  - uniones
---

# Progreso: uniones portables

Registro de la fase `implement`. Plan: [plans/uniones-portables.md](../plans/uniones-portables.md). Regla vigente: **no se instala nada ni se escribe en las teles** hasta que el usuario avise.

## Decision queue

- [resuelta] Q1 — La migración deja de unir 623 de las 9 149 series antiguas (9 934 series después; cifras tras corregir T009, antes 620/9 928): 450 tienen alguna ficha sin enlace de AniList que solo la memoria colgaba de la serie, 107 comparten anime de AniList pero las condiciones de temporada/formato de una misma fuente las separan (p. ej. «shingeki-no-kyojin-temporada-2» y «…-2-castellano»), 66 tenían enlaces de animes distintos (varias son uniones erróneas, p. ej. Nanatsu no Taizai 154197 con 20789). Decidir antes de T017 (conmutación) si se acepta tal cual (decisión del 28-nov: «aceptar la pérdida»), si las fichas sin enlace se vuelven a emparejar antes, o si se convierten en `unir` explícitas las que el usuario confirme tras revisar el informe. Evidencia: `MigrationTest` caso real (`DROPPED categorias`), tarea T009.
  **RESUELTA el 28-nov-2026 por el usuario (mensaje propio): «aceptar la pérdida; si eran correctas se corregirán, si eran erróneas no pasa nada».** Se migra tal cual; sin re-emparejado previo ni revisión manual.

## T001 — Inventario de usos del id de serie (28-nov-2026)

Comando de la comprobación: `grep -rn "seriesId.toInt\|seriesIdOf(.*).toInt" app/src/main` → sin resultados. Búsquedas añadidas: conversiones `toInt/toDouble/toFloat` sobre ids, comparaciones con números, `ORDER BY`/`MAX` y `getInt/asInt` en los ficheros de series y en `control/`.

| Uso | Dónde | ¿Seguro con 63 bits? |
|---|---|---|
| Tipo `Long` en tablas y clases (`Ficha`, `FavoriteAV1`, `Record`, `SeriesWork`, `SeenIndex`, `matchesFavorite`) | todas | sí |
| `seriesId > 0`, `!= 0L` (validez; `0` = «sin id») | `KaizenProgress.Key.isValid`, `CatalogSnapshot`, `LedgerBackup`, `KaizenUi`, `SeenFilter`, `withSeries` | sí, **siempre que el id sea > 0** (el bit de signo a 0 lo garantiza) |
| Texto: `"#$seriesId"`, `seriesId.toString()`, claves `s:<id>#<n>` | `KaizenUi`, `SeriesIds.fichasOfKeys`, `KaizenProgress` | sí (decimal de hasta 19 cifras) |
| `ORDER BY`/orden por id | `MergeProposals` (`sortedBy { it.seriesId }`) | sí; solo ordena y es determinista (el orden por hash ya no es cronológico: no hay nada que dependa de ello) |
| Contador `highWater()` / `newSeries` | `FichaTable`, `SeriesIds`, `CatalogBuilder:565` | **no** es compatible (suma 1 al mayor): se retira en T018; hasta T017 no se usa con ids nuevos |
| `NEW_ID_BASE` | `AnimeIdentity` | no aplica: es el id de *anime* (`aid`), otra cosa |
| JSON de las copias | campos `Long` de Gson | sí en la app; en JSON de ficheros ajenos los ids van como 16 hexadecimales (contrato §3) |
| Herramientas | `tools/audit/*.py` (31 usos) | sí: Python usa enteros sin límite; ningún `.js` de `tools/` lee ids de serie |
| `AdbControlReceiver` | `split` solo pasa fichas a `detachGroup` | sí |

**Resultado:** ningún «no» sin tarea. El único punto incompatible (contador) tiene su retirada en T018. T001 hecha.

## T002 + T003 — FichaId (28-nov-2026)

- Rojo previo: `FichaIdTest` no compilaba (`Unresolved reference 'FichaId'`).
- Pruebas: `FichaIdTest` 9 de 9 en verde (vectores calculados con Python `hashlib`, independientes del código; tildes, no ASCII, slug y fuente vacíos, sal, hex ida y vuelta, `parse` hostil, colisión inyectada en dos órdenes). Con `REPRO_DIR=backups/tv-2026-11-28`: 22 685 fichas del catálogo, 0 colisiones.
- Compilación y suite: `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL; `tools/backslash.py eol check` limpio.
- Seguridad: función pura sin E/S ni secretos; `parse` rechaza todo lo que no sea 16 hexadecimales minúsculos de un id `> 0`.
- Trazabilidad: AC5 (id estable y portable) y AC12 (colisiones). Sin comportamiento nuevo en la app: `FichaId` aún no lo usa nadie (aditivo).
- No ejecutado: auditoría independiente (se hace por lote al cerrar T014), tier de `rsc risk` no recalculado aún.

## T004 + T005 — Decision, RuleSet y RuleStore (28-nov-2026)

- Pruebas: `RuleStoreTest` 14 de 14 en verde (fusión conmutativa, asociativa e idempotente en 10 000 conjuntos aleatorios con semilla fija; lápidas; marca de Lamport; JSON en hexadecimal con texto estable; 24 ficheros ajenos corruptos u hostiles rechazados enteros; almacén atómico; fichero local ilegible no se pisa).
- Control negativo: quitando el desempate por equipo de `beats`, la prueba de 10 000 conjuntos falla (mutante detectado); restaurado. Límite: prueba un solo mutante, no todos los posibles.
- Rojo previo no ejecutado por separado: la prueba y el código se escribieron seguidos y la prueba nunca compiló sin él; el mutante hace de control de fallo.
- Compilación y suite: `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL (tras cambiar `FUTURE_MARGIN` a `Duration` por `DurationGuardTest`); `eol check` limpio.
- Seguridad: validación estructural de todo fichero ajeno (versión 2, ≤ 20 000 decisiones, ids hex16 válidos y distintos, https y ≤ 400 en portadas, `by` ≤ 64, marca ≥ 0 y ≤ ahora + 1 día); un defecto rechaza el fichero entero.
- **Desviación anotada:** el plan pedía rechazar «fuente desconocida». Las decisiones nombran fichas por hash y la fuente no se puede leer; una decisión sobre una ficha que aquí no existe queda inerte (la partición la ignora, T007) y no invalida el fichero, para no perder las del otro equipo cuando su catálogo va por delante.
- Trazabilidad: AC3, AC4, AC12. Aditivo: nadie usa aún `RuleStore`.

## T006 + T007 — Partition (28-nov-2026)

- Pruebas: `PartitionTest` 16 de 16 en verde: condiciones de hoy (x/x-latino y años, mismo anime de AniList y años, misma temporada y formato dentro de una fuente, sin enlace no se une por nombre), uniones del usuario, **separar gana** a unión, AniList y sufijo latino y a una cadena de uniones, decisiones sobre fichas inexistentes inertes, lápida sin efecto, 300 mundos aleatorios (semilla fija) con misma salida en cualquier orden de fichas y de decisiones, salida ordenada por id, «dos equipos» sin memoria entre cálculos.
- Humo: 28 280 fichas sintéticas → 11 864 grupos en 0,42 s (umbral 10 s). Con las fichas reales de la copia del 28-nov (22 685, enlaces aplicados, sin reglas): 9 020 grupos, el mayor de 9 fichas, 0,31 s; ya no sale el grupo de 17 que la memoria mantenía.
- Controles negativos: sin la comprobación de separaciones al fundir fallan 3 pruebas; sin la comprobación de temporada/formato falla la de misma fuente. Límite: dos mutantes, no demuestran toda violación posible.
- Cambio de apoyo: `JoinRules.shapeOf` (temporada y formato de un slug) y `sameShape` la reutiliza, sin duplicar lógica. Comportamiento igual.
- Compilación y suite: `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL; `eol check` limpio.
- Pendiente de T016: comparar con el agrupado actual sobre datos reales (aquí solo se mide tamaño y rapidez, no igualdad con hoy).
- Trazabilidad: AC3, AC4, AC5, AC12. Aditivo: nadie usa aún `Partition`.

## T008 + T009 — Migration.plan (28-nov-2026)

- Pruebas: `MigrationTest` 10 de 10 en verde, con fakes (uniones sin repetidos y encadenadas por la ficha menor, separaciones por ficha extendidas al grupo unido, separación dentro de un grupo unido sin escribir, portada a la ficha menor, huérfanas aparte, enlace que evita «unión que desaparece», pura y repetible, `titles` vacío/ilegible/versión 1 sin decisiones) y el caso real de la copia del 28-nov.
- Caso real (`REPRO_DIR=backups/tv-2026-11-28`): favoritos 303, vistos 6 765, separaciones 323, uniones 14 (14 únicas), portadas 31, claves huérfanas 107, 28 280 fichas con id nuevo > 0. Resultado: 1 962 `separar`, 50 `unir`, 28 `portada`, 201 reglas huérfanas; ninguna separación aplicada se rompe en los grupos nuevos; 0,6 s.
- **Hallazgo:** 620 series antiguas dejan de estar unidas (ver Decision queue, Q1). No es un fallo del código sino lo que sostenía la memoria; la decisión del 28-nov de aceptar la pérdida se tomó sin conocer la cifra.
- Control negativo: limitando las separaciones a la primera ficha de cada lado falla la prueba de separaciones; restaurado. Límite: un mutante.
- Compilación y suite: `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL; `eol check` limpio.
- Desviación menor: `Migration.plan` recibe un cuarto parámetro opcional `yearOf` (los años que usa `Partition`), no previsto en la interfaz del plan.
- Trazabilidad: AC6, AC7, AC8. Aditivo: nadie llama aún a `Migration`.

## T010 — SeriesLedger.apply (28-nov-2026)

- Pruebas: `SeriesLedgerApplyTest` 8 de 8 (unir, separar con reparto del progreso a la parte con más fichas y desempate por id menor, alta de fichas desconocidas, repetir no escribe, fichas ajenas intactas, ids > 0, fallo de filas del usuario no sigue el progreso, memoria con ids nuevos). Orden comprobado: `begin → followLedger → end → progress`.
- `apply` es una función nueva; `idOf`, `detach`, `join` y el contador **no se han tocado** (se retiran en T017/T018). Por eso `idOf` aún no devuelve `FichaId` (la interfaz del plan lo pedía): cambiarlo ahora cambiaría el comportamiento.
- Límite: las filas reales de favoritos/vistos (`UserRowsDao.followLedger`, SQL de Room) no se prueban aquí (no hay Room en las pruebas JVM): se usa un fake; el SQL no cambia.
- Rojo previo no ejecutado por separado (la prueba no compilaba sin `apply`).

## T011 + T012 — UserDecisions y splitGroups (28-nov-2026)

- Pruebas: `UserDecisionsTest` 11 de 11 y `SplitDecisionsTest` 6 de 6. Cada gesto del §2.2 tiene su caso: unir (quita separaciones previas, solo lápidas de pares que estaban separados), separar una ficha, separar todas, portada (ficha menor; null la quita; no https rechazada), rehacer uniones (conserva separaciones y portadas; idempotente), marca por encima de decisiones futuras ya vistas, fichero local ilegible no se pisa. `splitGroups`: tras separar, ni AniList ni el fichero antiguo de otro equipo (varias veces) ni una unión nueva de otro equipo juntan lo separado.
- Mutantes: sello fijo en `merge` → fallan 2 pruebas; `splitGroups` sin escribir separaciones → fallan 3. Límite: dos mutantes.
- `splitGroups` devuelve 0 si hay menos de dos grupos o no se pudo guardar, si no el número de grupos no vacíos.
- Sin cablear: nada llama aún a `UserDecisions` (T017). El `RuleStore` compartido (fichero `rules.json`, `device` = `SyncManager.deviceId`) se crea en T017.

## T013 — Lápidas de enlaces de AniList (28-nov-2026)

- Añadido: `Removals.linkKey`, `Parsed.link`, `parse` acepta `l/fuente:slug`, `withLinkRemoved`/`noteLinkRemoved`, «l/» entra en `massiveAny`; `SyncKeys` trata un enlace sin tocarlo (`isPresent` null, `canon` la propia clave, `remove` lo ignora) para que una clave nueva no se tome por capítulo; `AnilistShare.linksToTake(…, removedAt = emptyMap())` omite un enlace remoto si hay lápida con fecha ≥ la del enlace.
- Pruebas: `AnilistShareTest` ampliada (2 casos nuevos), `RemovalsLinkTest` 7; `RemovalsTest` 12 y `SyncKeysTest` 8 siguen en verde. Mutante `>=` por `>` detectado.
- **Sin cablear (va en T017):** anotar la lápida donde se quita de verdad un enlace (`AnilistSyncRunner.kt:187`, los «dudosos»; los `deleteAuto` de `AnilistSync.kt:111` y `:184` solo borran para reescribir y no son quitar), pasar `removedAt` desde `AnilistShare.run`, y que `SyncManager` aplique las lápidas ajenas `l/` quitando el enlace local.

## Lote T010–T013 — controles

- `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL (una sola ejecución tras la última edición); `eol check` limpio.
- No ejecutado: auditoría independiente (se hace por lote al cerrar T014/T016).

## T014 — Sincronización versión 3 (28-nov-2026)

- `KaizenBackup.Data.rules` (JSON de `RuleStore`), `RULES_FORMAT = 3`; `decode` acepta 2..3 (1 y 4 siguen rechazadas). Nuevo `RulesSync.apply(data, store)`: de una copia de versión < 3 no entra ninguna regla ni grupo (se cuenta «reglas ajenas de versión N ignoradas: k»); de la 3 se funde con `RuleSet.merge` solo si cumple el contrato; si no, se rechaza entera y sin efecto. `RuleStore.parseRemote` añadido.
- Pruebas: `KaizenBackupV3Test` 10 de 10 (fichero antiguo de la NAS con la unión mala no cambia nada; corrupto, hostil —20 001 decisiones—, con marcas futuras o de formato 1 no cambian nada; nuevo entra y es repetible; más nueva gana, más vieja no; una unión nueva no deshace una separación; fichero local ilegible no se pisa). Mutante (rechazo convertido en conjunto vacío) detectado.
- **Sin cablear:** `VERSION` de escritura sigue en 2 y `merge`/`buildData` siguen con `groups`/`titles` hasta T017; `Data` conserva `titles` y `groups` para leer copias viejas.

## T015 — Migración de arranque (28-nov-2026)

- `MigrationRun.runIfNeeded(env)` sobre una interfaz `MigrationEnv` (fakes en las pruebas; el entorno real —`titles.json`, marca `uniones_formato`, `backups/`, `SyncManager.rebase()`— se escribe en T017). Orden: plan puro → informe (no se pisa el de un intento anterior: `-reintento`) → decisiones a `rules.json` con la marca (fecha) de `titles.json` → agrupado puro + `apply` (una transacción) → marca → `titles.json.v1` → `afterCommit`.
- Pruebas: `MigrationRunTest` 8 de 8: éxito, línea de registro con reglas huérfanas, informe con conteos/uniones que desaparecen/huérfanas, fallo de la base (sin marca ni cambios y el siguiente arranque termina), segundo arranque `Skipped`, caída de la marca tras escribir la base (el reintento no estropea nada ni pisa el informe), instalación sin `titles.json`, `rules.json` local ilegible (falla sin tocar). Mutante (ignorar el resultado de guardar `rules.json`) detectado.
- **Pendiente para T017:** subir `RULES_VERSION` de la fotografía del catálogo (cambia el comportamiento: obliga a reconstruir) y el entorno real. Riesgo residual documentado: si el proceso muere entre `apply` y la marca, el progreso por serie ya se reasignó pero la marca no; el reintento no vuelve a calcular movimientos (ventana de milisegundos).

## T016 — Regresión con datos reales (28-nov-2026)

- `ReproUnionesV3Test` (con `REPRO_DIR`, `REPRO_DIR2`, `REPRO_NAS`, `REPRO_OUT`): de las decisiones migradas de la copia de la Shield (2 000) y de la BRAVIA (1 920) y con los dos `kaizen-estados-*.json` de la NAS, en los dos órdenes: **0 ids movidos** en los dos equipos (antes 8); tres reinicios idénticos; decisiones del otro equipo en los dos órdenes dan el mismo resultado; ningún grupo junta dos de las fichas vigiladas (Dragon Ball Z, High School DxD, Shigatsu).
- `python tools/audit/audit.py groups tmp_calidad/repro-20261128/{shield,bravia}` → **0 grupos sospechosos de 5 568 y de 6 024.**
- **Defecto encontrado y corregido por esta prueba (T009):** la primera versión de la migración unía *todas* las fichas de cada serie de una unión del usuario, así que arrastraba mezclas que solo hacía la memoria (Gugure Kokkuri-san + Rockman EXE Beast, New Game + New Game 2): el audit daba 1 sospechoso en la Shield y 2 en la BRAVIA. Ahora cada serie entra por su **parte dominante** (el grupo que ya forma sin memoria con más de sus fichas); lo que queda fuera se informa. Uniones escritas: de 50 a 9. Prueba añadida (`una union del usuario no trae las fichas que solo la memoria tenia…`).
- Límite: no se ha probado en una TV; el estado «simulado» es el agrupado puro sobre la fotografía del catálogo de cada copia (22 685 fichas), no la base de datos.

## Lote T014–T016 — controles

- `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL tras la última edición de código (la regresión con datos reales necesita las variables `REPRO_*`; se ejecutó aparte, en verde); `eol check` limpio.
- No ejecutado: auditoría independiente por lote (pendiente antes de T017); `rsc risk` por tarea no recalculado.

## Auditoría independiente T001–T016 y correcciones (28-nov-2026)

Auditor: subagente `auditor-bee` (solo lectura; no pudo ejecutar `git` ni leyó spec/plan/pruebas: **no certifica fidelidad a la spec**, que sigue sin auditar). Veredicto: APROBADO CON CORRECCIONES (4 altos, 8 medios, 4 bajos, 2 notas). Cada hallazgo se comprobó antes de corregirlo:

| Hallazgo | Comprobado | Corrección | Evidencia |
|---|---|---|---|
| ALTO `rules.json` inutilizable al pasar de 20 000 decisiones (tope de ficheros ajenos aplicado también al local) | sí, leyendo `parse` | tope local 200 000 (`MAX_LOCAL`) distinto del ajeno (20 000); `update` no escribe si lo pasaría | `RuleStoreTest` (2 casos) y `MigrationRunTest` con 150×150 fichas = 22 500 `separar` |
| ALTO progreso `s:<id>` huérfano si cae el proceso tras la base | sí, `apply` retornaba antes y el reintento no lo rehacía | mapa pendiente persistido antes de la transacción (`PendingProgress`, `series-progress-pending.json`), compuesto en cadena, restaurado si la transacción falla y reaplicado al empezar el siguiente `apply` | `SeriesLedgerApplyTest` (+3, 11 en total) |
| ALTO (hipótesis) `UPDATE OR IGNORE`+`DELETE` pierde favoritos y vistos con cadenas de ids | **sí, reproducido** en SQLite con el DDL real: el SQL viejo deja solo la fila de la ficha que sale y borra la de la que entra | `UserRows.followLedger` en dos fases (aparcar en id negativo y entrar al definitivo) | `tools/audit/check_followledger.py` (viejo pierde, nuevo no); Room compila las nuevas consultas |
| MEDIO `ProgressMap.rekey` depende del orden en cadenas | sí, prueba en rojo | decide con foto de claves y aplica en dos fases, orden fijo | `ProgressMapTest` (+2) |
| MEDIO `RuleSet.with` cuadrático | sí | `withAll` (una copia); `parse`, `Migration` y `UserDecisions` lo usan | `RuleStoreTest` 20 000 en < 5 s |
| MEDIO un cerrojo por almacén | **sí, reproducido** (prueba de dos hilos falla al quitar el cerrojo único) | cerrojo único del proceso; `load()` también lo toma | `RuleStoreTest` |
| MEDIO escritura sin `fsync` ni copia | sí | `fsync`, `ATOMIC_MOVE`, copia `rules.json.bak` y lectura de la copia si el principal no se lee | `RuleStoreTest` |
| MEDIO sin guarda `a≠b` | sí | `withAll` ignora unir/separar de una ficha consigo misma | `RuleStoreTest` |
| MEDIO `archiveTitles` fallido dejaba sin `afterCommit` | sí | `afterCommit` antes y el archivo es solo un aviso; además se relee lo escrito | `MigrationRunTest` (+2) |
| BAJO tope de texto, desbordamiento de `stamp`, `find` recursivo | sí | `MAX_REMOTE_TEXT` 8 MB, saturación, `find` iterativo | `RuleStoreTest` |
| **Hallazgo propio, no del auditor (ALTO)** | la copia `.bak` destapó que una **lápida de portada** (sin URL) se escribía pero la lectura la rechazaba: el fichero entero pasaba a «vacío» y se perdían todas las decisiones; mis pruebas lo daban por bueno por accidente | `parse` acepta una lápida de portada sin URL (la vigente sigue exigiéndola) | `RuleStoreTest` (round-trip) |

No corregido, con motivo: marca futura que rechaza el fichero entero (decisión de la spec; falla cerrado y queda en el registro), favorito arbitrario al fundir dos (ya se anota; comportamiento previo), `FichaId.assign/collisions` sin cablear (0 colisiones en 22 685 fichas; se cablea o se borra en T017/T018), `AnilistShare.run` sin `removedAt` y `SyncKeys.remove` ignorando `l/` (T017).

Controles tras las correcciones: `:app:testDebugUnitTest :app:assembleTv` → BUILD SUCCESSFUL; regresión real (`ReproUnionesV3Test` + `MigrationTest`): 0 ids movidos, `audit.py groups` 0 sospechosos en las dos; `check_followledger.py` OK; `eol check` limpio. Mutantes añadidos y detectados: tope local, cerrojo único. Q1 resuelta (aceptar la pérdida). Pendiente: segunda pasada del auditor sobre las correcciones y sobre spec/plan (no leídos en la primera).

## Segunda auditoría (HEAD c8019cc, 28-nov-2026)

Veredicto del auditor: APROBADO CON CORRECCIONES, sin críticos. Alcance parcial (no compiló ni ejecutó pruebas; no leyó cuerpos de pruebas ni `SeriesMatch`/`LinkEvidence`/`takeIncoming`).

| Hallazgo | Verificado | Decisión |
| --- | --- | --- |
| MEDIO-1 `pendingProgress.write` antes del commit: si el proceso muere ahí, el arranque siguiente mueve el progreso a ids que la tabla no tiene | Sí, por lectura del código | Corregido: `resumePendingProgress` solo aplica entradas cuyo destino ya está en la tabla y descarta el resto; 2 pruebas nuevas (rojas antes), una antigua ajustada |
| MEDIO-2 `rules.json` ilegible sin `.bak`: `update` devuelve false siempre | Es el diseño (falla cerrado, no se pisa lo del usuario) | Sin cambio. T017: mostrar el fallo al usuario y registrar cada recuperación desde `.bak` |
| Colisión de ids en `Partition` (spec: avisar y no unir) | Sí; probabilidad ~4e-11 con 28 k fichas, 0 en datos reales | Aceptado y documentado; `FichaId.collisions` sigue sin cablear |
| BAJO-4 merge y split del mismo par en `titles.json`: se descarta la separación | Hipótesis; el formato antiguo no guarda orden por regla | Pendiente de decisión; se anota en el informe de migración si ocurre |
| BAJO-5 informe de reintento tras caída cuenta como huérfano lo ya migrado | Sí, solo cosmético | Sin cambio |
| BAJO-1 UserRows dos fases | El auditor lo da por correcto | Sin cambio; T017/T023: comprobar que nadie escribe `seriesId` negativo |

Puntos de cableado que el plan de T017 no nombraba (añadidos a T017):
1. `LedgerBackup`/`LedgerBackupFile`: restaura ids de serie antiguos; retirarlo o hacerlo inocuo.
2. `UserDB.kt` `SeriesIdStore(..., UserTitles::highestRuleId)`: depende de `UserTitles`; T018 no compila sin tocarlo. La migración Room 7→8 con `SeriesRedirect` no se toca.
3. `FavoriteAV1.withSeries` y `Record` llaman a `SeriesLedger.idOf`: debe devolver el id de grupo o `FichaId.of`.
4. `SyncKeys.canon` y `Presence.isPresent` usan `idOf` en `f/`, `e/`, `c/`, `r/`: portables solo cuando `idOf` pase a ser `FichaId`.
5. `AdbControlReceiver.kt:290` sigue en `SeriesLedger.detachGroup` (SPLIT → `UserDecisions.splitGroups`).
6. `CatalogMenu.kt:30` y `LibrarySettings.kt:90` (`UserTitles.rules`, `resetJoins`) pasan a `UserDecisions`.
7. Los gestos de `UserDecisions` hacen fsync bajo cerrojo global: llamarlos siempre desde hilo de fondo.

Controles tras la corrección: `testDebugUnitTest` completo y `assembleTv` en verde; `eol check` limpio.

## T017 — Conmutación (28-nov-2026, sin instalar)

Cuatro commits locales (4772003 y siguientes) y un quinto con sincronización, lectores y versión. Qué cambia de comportamiento:

- **Agrupado:** `CatalogBuilder.writeCatalog` agrupa con `Partition` (fichas + enlaces de AniList + decisiones del usuario) y escribe los ids con `SeriesLedger.apply`; ya no hay contador ni memoria. `RULES_VERSION` 11→12 (catálogos y fotografías antiguos no valen) y `REGROUP_LOGIC_VERSION` 3.
- **Ids:** `SeriesLedger.idOf` y las fichas nuevas (`ensureFicha`) toman `FichaId.of`; `SeriesIdStore` ya no depende de `UserTitles`. `LedgerBackup` queda sin efecto (no se restaura ni se guarda; T018 lo borra).
- **Decisiones:** `UserRules` (un `RuleStore` en `rules.json`, caché de portadas y separaciones, `changes`, `edit`, gestos). `CardMenu`, `SeriesDetailScreen`, `SeriesDialog`, `LibraryDialog`, `LibrarySettings` (rehacer uniones ya no vacía el catálogo: reagrupa en segundos), `CatalogMenu` y `AnimeSource`/`Catalog` (portadas, hermanas) leen y escriben decisiones. `SeriesDedupe`, `seriesKeyOf` y `MergeProposals` usan la interfaz `SeriesRules` (`UserSeriesRules`; `TitleRules` la implementa hasta T018).
- **Si `rules.json` es ilegible** no se reagrupa (`RuleStore.loadOrNull`, `UserRules.fresh` lanza): agrupar sin las separaciones las desharía.
- **Arranque:** `AppMigration` (entorno real de `MigrationRun`: marca `uniones_formato` en `kaizen_repairs`, informe en `backups/`, `titles.json` → `titles.json.v1`, `SyncManager.rebase`) tras cargar el libro; antes, `resumePendingProgress`.
- **SPLIT:** `UserDecisions.splitGroups`; el reagrupado y después `SyncManager.rebase` van en segundo plano.
- **Sincronización:** `KaizenBackup` escribe versión 3 (`rules`, sin `titles` ni `groups`); `joinGroups` funde las reglas del otro equipo y reagrupa antes de fundir filas; `merge` también (importación por ADB). Lápidas de enlaces: `AnilistSyncRunner` anota los enlaces dudosos quitados (`SyncManager.noteLinksRemoved`) y `AnilistShare.run` recibe `removedAt` (propias y ajenas). Pendiente de medir en la Shield: criterio 10.
- **Versión** 6.3.0 (versionCode 266).
- **Endurecimiento** que salió al probar: el renombrado de `rules.json` se reintenta 5 veces (en Windows un lector externo lo hacía fallar y la prueba de concurrencia perdía 1 de 80 cambios; 6 ejecuciones forzadas en verde).
- Las pruebas que codificaban el libro viejo se reescribieron con su razón: `CatalogBuildCoreTest` (agrupa por decisiones del usuario en vez de editar ids a mano), `FichaStoreTest` (id de ficha), `LedgerBackupTest` (la copia antigua ya no restaura).

Controles: `ship.js check` limpio (1473 pruebas, `assembleTv`); T016 con los datos reales en verde (0 ids movidos con los ficheros de la NAS en los dos órdenes, 1999 y 1920 decisiones migradas, ambas bajo el tope de 20 000).

No hecho (T018): borrar `UserTitles`, `TitleRules`, `SeriesResolver.resolveSeries`, `SeriesLedger.join/detach/detachGroup/splitAll`, `LedgerBackup`, `SeriesIds.assign` y el resto del código viejo.
Limitación conocida: una tele con la 6.2.22 no lee los ficheros de versión 3 (los toma por no válidos) hasta que se reinstale.

## Auditoría 3 de T017 y correcciones (28-nov-2026)

Veredicto del auditor: APROBADO CON CORRECCIONES, sin críticos ni altos. No compiló ni ejecutó pruebas; no leyó `Partition`, `FichaTable` entero, `KaizenProgress.rekey` ni los cuerpos de todas las pruebas.

| Hallazgo | Decisión |
| --- | --- |
| M1 un `titles.json` que existe y no se lee se migraba como «sin reglas» y se ponía la marca | Corregido: `AppMigration.titlesText` lanza; prueba en `MigrationRunTest` (marca 0, base intacta, el reintento migra) |
| M2 la portada se guardaba en la ficha menor y dejaba de verse si entraba una con menor id | Corregido: `coverOfSeries` busca en todas las fichas de la serie y gana la más reciente (`CoverPick`, prueba) |
| M3 las lápidas ajenas de enlaces no quitaban el enlace local | Corregido: `AnilistShare.linksToDrop` (solo automáticos aplicados con fecha ≤ lápida), cableado en `AnilistShare.run`, reagrupa si quitó alguno; prueba |
| M4 los gestos reagrupaban sin `SyncManager.rebase` (lápida `f/` falsa en el otro equipo) | Corregido: `UserRules.changed` hace regroup y después rebase |
| M6 la caché se reconstruía en el hilo principal tras cada cambio, bajo el cerrojo de `rules.json` | Corregido: se rehace en segundo plano y se publica lista (la vieja sirve entretanto); `UserRules.warm()` al arrancar. También cierra B1 (carrera de la caché) |
| M7 `splitGroups`/`separateAll` podían pasar de 20 000 decisiones (los otros equipos rechazan el fichero entero) | Corregido: el gesto no se guarda si no cabe; prueba (150×150 se rechaza, uno pequeño vale) |
| M9 `noteLinksRemoved` anotaba también los «probable» y «sin resultado» | Corregido: solo enlaces aplicados con anime |
| B3 `SeriesLedger.apply` sin serializar | Corregido: `@Synchronized` |
| M5 la migración agrupa toda la tabla `Ficha` y `regroup` solo las fichas del catálogo | Aceptado: igual que antes (el agrupado solo trata fichas del catálogo); una ficha solo del libro conserva el id que le dio la migración |
| M8 `SPLIT` con grupos parciales solo separa entre los grupos listados | Es lo definido en T012; a documentar en `control-por-adb.md` (T020) |
| B2/B4 coste de reagrupar bajo el cerrojo de sincronización y de `separated` | Sin cambio; a medir en la Shield (AC9) |
| B5 código viejo definido y sin llamadores | T018 |
| M10 el cableado de `CatalogBuilder` (`rules`, `applyGroups`) no tiene prueba | Pendiente: el núcleo se construye con dependencias de Android; se cubre en la Shield (T024) |
| AC14 restauración no probada | T022 |

## T018 — Retirada de lo viejo (28-nov-2026)

Borrado (sin llamadores de producción tras T017): `UserTitles`, `TitleRules` (y `siblingFichas`), `CoverGuard`, `LedgerBackup` (+ `series-ledger.json.gz`), `SeriesResolver.resolveSeries` (queda `entryOf`), `SeriesIds.assign`, `FichaId.assign` y su sal, `JoinRules.safeGroups`/`sameShapePerSource`/`sameShape`, `SeriesLedger.join/detach/detachGroup/splitAll/saveBackup/restoreBackupIfEmpty/followMoves`, `SeriesRegistry`, `SeriesIdDao.newSeries/putRegistry/moveSeries/splitAllSeries`, `FichaDao.moveSeries/highWater`, `UserRows.moveFavorites`. `SeriesIdStore` ya no tiene contador. La restauración desde fotografía solo repone el mapa (sin redirecciones: las fotografías anteriores a `RULES_VERSION` 12 no valen).
`FichaId.collisions` queda y se cablea: `CatalogBuilder.writeCatalog` avisa (log de error) si dos fichas distintas dan el mismo id; no puede «no unirlas» porque el id debe ser portable (probabilidad ~4e-11, 0 en datos reales).
Pruebas: se borraron las de lo retirado (`TitleRulesTest`, `UserTitlesExportTest`, `UserTitlesMatchingTest`, `SiblingFichasTest`, `SeriesIdsTest`, `LedgerBackupTest`, `CoverGuardTest`, `ReproUnionesTest` antiguo, y en `androidTest` `TitlesRoundTripTest`, `BackupPortabilityTest`, `LedgerRestoreTest`); `SeriesResolverTest` conserva las 4 de `entryOf` (el agrupado lo cubre `PartitionTest`); `SeriesLedgerTest`, `FichaStoreTest`, `FichaIdTest`, los DAO de `androidTest` y `MergeProposalsTest`/`SeriesDedupe` (con `FakeRules`) se adaptaron.
Controles: `ship.js check` limpio; `code_graph.py dead` 0 candidatos; `grep TitleRules|translateIds|joinGroupsNow|UserTitles` en `app/src/main` solo en comentarios; `compileDebugAndroidTestKotlin` compila.

## T019–T021 y T022–T025: estado real a 1-dic-2026

**Aprobación del usuario (mensaje propio, 1-dic-2026): «T022 a T25 aprobado».** Se registra como aprobación de las tareas con el alcance que ya tienen en el plan; no autoriza por sí sola ninguna acción nueva en un equipo (cada paso que falte sigue pidiendo su validación expresa).

| Tarea | Estado | Evidencia |
| --- | --- | --- |
| T019 `audit.py groups`/`unions` con copias v3 | hecha | commit `0dadc00` |
| T020 documentación | hecha | commit `8c2e36a`; revisada de nuevo el 1-dic (arquitectura, mapa del código, red) |
| T021 cierre en el PC | hecha | tres auditorías independientes, 0 sospechosos con datos reales |
| T022 copia previa y prueba de restauración | **copia hecha; prueba de restauración omitida por decisión del usuario (29-nov, «A4»)** | `backups/tv-2026-11-29/`; AC14 (restauración probada) queda **abierto**; vuelta atrás aceptada como R2 (desinstalar, instalar 6.2.22 guardado, restaurar copia), sin probar |
| T023 instalar y migrar en la Shield | hecha (29-nov) | 6.3.0 (266, `e50f158`) con `tv.js deploy --apk`; migración en 34 s (9105 → 9593 series, 2016 separaciones, 9 uniones, 201 reglas huérfanas); 303 favoritos y 6769 vistos intactos; 0 FATAL/ANR |
| T024 verificar en la Shield | **parcial** | hechos: tres reinicios sin repetir la migración, reagrupado de 5 a 14,6 s (límite 68 s), `IMPORT` de `kaizen-estados-b93d5840` (0 altas), partición reconstruida en el PC con 0 sospechosos de 6107. Faltan: `SPLIT` de prueba con su deshacer, decisión sobre `kaizen-estados-99b1df70` (añadiría 7 favoritos y 57 vistos), comprobación con el mando de las pantallas que toca T017 y `audit.py groups` medido en la propia tele |
| T025 BRAVIA desde cero | **parcial** | BRAVIA actualizada encima a la 6.3.0 (29-nov, copia previa `…-1150`, migración en 227 s, 0 FATAL/ANR); release 6.3.0 publicado (30-nov). Faltan: reinstalación desde cero (variantes A y B), `push` de semillas a `kaizen-sources` (las generadas el 29-nov no se publicaron: llevaban 383 enlaces del incidente de las 11:46), y la comparación de series con la Shield (AC5: enlaces de AniList distintos, 9916 frente a 9599 series) |

Deuda para cerrar la spec: AC5 (misma partición en ambas teles a igualdad de enlaces), AC13 (reinstalación desde cero) y AC14 (restauración probada).

## T024 en curso (1-dic-2026): pasos 1 a 3 hechos, paso 4 parado

- **Paso 1 (lectura, Shield):** 304 favoritos, 6807 vistos, 7322 fichas; `sync_auto=true`, `repo_descargas=false`, `smb_auto=false`, `smb_descubrir=false`.
- **Paso 2 (copia previa):** `kaizen-backup-20261201-101812.json` creada en la Shield y bajada a `backups/tv-2026-12-01/` (58 ficheros; JSON legible y `anilist-links.json.gz` descomprime; restauración no probada).
- **Paso 3 (`groups`):** `audit.py groups` sobre la copia da 151 sospechosos, pero usa `catalog-snapshot.json.gz` del 28-nov (anterior a la migración): no vale. Con `PartitionDeCopiaTest` (`REPRO_COPY=backups/tv-2026-12-01`): 28538 fichas, 26255 enlaces aplicados, 9679 series, 2016 separaciones, 9 uniones, 0 separaciones rotas y **`audit.py groups` = 0 sospechosos de 6150**. Es una reconstrucción en el PC, no una medida en la tele (C2 solo cumplido por esa vía).
- **Paso 4 parado:** el `SPLIT` escribe decisiones *separar* que se sincronizan (`sync_auto=true`) y **no existe una acción ADB que las deshaga** (la documentación dice «no borra nada»; en `UserDecisions` solo hay `separate`/`separateAll`). El paso 6 del plan («deshacer el SPLIT») no tiene mecanismo comprobado. Se pide decisión al usuario antes de ejecutar.

## T024 cerrada con lo medible (1-dic-2026)

Decisión del usuario: **opción A, omitir el `SPLIT` de prueba por ahora**. Paso 8 hecho: 0 `FATAL` y 0 ANR en `debug.log` y logcat. Informe en [verifications/uniones-portables-2026-12-01.md](../verifications/uniones-portables-2026-12-01.md). Quedan abiertos: comprobación con el mando (la hace el usuario), C7 sin medir hoy, `SPLIT` de prueba (sin forma de deshacer), AC14, AC13 y AC5.
