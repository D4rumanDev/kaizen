---
type: plan
title: Plan — Uniones de series portables entre equipos
description: "CÓMO se consigue lo que fija la especificación uniones-portables: identidad de ficha por hash, reglas por ficha con tiempo, agrupado puro y sincronización versionada."
tags: [sdd, plan, uniones, sincronizacion]
timestamp: 2026-11-28T17:00:00Z
topic: sdd
slug: uniones-portables
status: draft
---

# Plan — Uniones de series portables entre equipos

> Slug: `uniones-portables` · Spec: [uniones-portables](../specs/uniones-portables.md) (aprobada el 28-nov) · Constitución: [constitution](../constitution.md)
> Antecedentes de diseño: [propuesta](../../propuesta-uniones-portables.md) · [plan de actuación en equipos](../../plan-uniones-portables.md) (etapas 0 a 10; este documento es el CÓMO del código, aquel el orden de operación sobre las teles)

## 0. Restricciones globales (se respetan en toda tarea, literales)

- **Ninguna instalación ni escritura en equipos** hasta que el usuario avise («no instales nada hasta que te avise», 28-nov). Todo el trabajo de este plan ocurre en el repositorio y el PC; los commits se publican en `main` (abierta) pero **no se instalan**.
- **Cada commit deja `:app:assembleTv` y `:app:testDebugUnitTest` en verde** y no cambia el comportamiento de la app hasta el commit de conmutación (**T017**). Antes de él, el código nuevo convive sin usarse; después, el viejo se retira (**T018**).
- **Id de ficha:** SHA-256 de los bytes UTF-8 de `fuente` + `0x00` + `slug original` (sin normalizar); los 8 primeros bytes como entero de 64 bits en orden de red (big-endian) **con el bit de signo a 0** (63 bits, siempre `> 0`). Versión del algoritmo `1`, congelada. En JSON, 16 caracteres hexadecimales en minúscula (nunca un número JSON). En el registro, los 8 primeros caracteres.
- **Id de serie** = el menor id de ficha de sus miembros (comparación numérica). Una ficha sola es una serie con su propio id de ficha.
- **Sin cambio de esquema de Room** (la tabla `Ficha` ya guarda `fuente`, `slug`, `seriesId` y el enlace de AniList); `check-migration` no cambia. `SeriesRegistry` ya no existe como tabla (el contador es solo memoria).
- **Formato nuevo de reglas y de copia de sincronización: versión 2 de reglas, versión 3 de copia** (`KaizenBackup.VERSION`). Los ficheros de versiones anteriores siguen importando favoritos, vistos, progreso y estados, pero **sus reglas y sus `groups` se ignoran**.
- **Marca de tiempo de una decisión** = `max(reloj local, mayor marca vista + 1)` (regla de Lamport): un equipo que recibe decisiones más nuevas nunca sella una anterior. Empate: gana *separar*; después, *unir*; después, *quitar*.
- **Resolución de conflictos (spec §Behaviour):** entre decisiones del usuario sobre el mismo par, la más reciente; una separación gana siempre a lo automático y a lo venido de otro equipo.
- **Umbral de rendimiento:** reagrupado de arranque ≤ **68 s** en la Shield (`debug.log`); en la BRAVIA se mide y se anota (hoy 66–76 s), sin umbral de contrato porque la spec no lo fija.
- **Datos que no pueden cambiar de cifra** al migrar: favoritos y vistos de la copia usada (hoy 303 y 6765), progreso en curso, estados («Mi lista»), 31 portadas.
- Constitución: compilación `assembleTv`, pruebas verdes, auditoría independiente por lote, D-pad intacto, documentación en `log.md`/`pendientes.md`, finales de línea respetados (`tools/backslash.py eol check`).

## 1. Contexto y restricciones que fijan el diseño

| Hecho (fuente) | Consecuencia para el diseño |
|---|---|
| El fallo se reproduce al aplicar las reglas del otro equipo: sin ellas 0 ids movidos; con el fichero de la NAS, 8 (`ReproUnionesTest`) | La entrada de reglas ajenas es el punto a cerrar; la prueba es la regresión (spec §Acceptance 2) |
| `TitleRules.translateIds` convierte cualquier id remoto con varias fichas en una unión (`TitleRules.kt:126`) y `fillFrom` no mira separaciones | Las reglas dejan de nombrar ids de serie: nombran fichas |
| `SeriesResolver` regla 3 (`idOf` conocido) mantiene unido lo ya unido y `joinSharingKeys` no respeta `isSplit` | El agrupado se vuelve función pura de (fichas, enlaces de AniList, reglas) |
| La tabla `Ficha` es la fuente de `seriesId`; `FavoriteAV1` (clave `seriesId`) y `Record` (clave `seriesId`,`number`) llevan `source`/`slug` y siguen a su ficha con `UserRows.followLedger` (`UPDATE OR IGNORE`) | Las filas del usuario no se reescriben a mano: se vuelve a derivar su `seriesId` desde la ficha |
| `KaizenProgress.Key` exige `seriesId > 0`; `rekey` y `migrateFichaKeys` ya mueven el progreso | Los ids nuevos deben ser positivos (63 bits) y el progreso usa los mismos movimientos |
| La sincronización de estados ya es **por ficha** (`Removals`: `f/fuente:slug`, `r/…`, `e/…`) y lleva lápidas | Las lápidas de reglas y de enlaces reutilizan `Removals`, sin mecanismo nuevo |
| `AnilistShare.linksToTake` acepta el enlace remoto cuando aquí no hay fila; quitar un enlace automático deja la ficha sin fila (`clearAutoLink`) | Es la causa más probable de las seis series «dudosas» que se quitan y vuelven en cada arranque: hace falta lápida |
| `AdbControlReceiver.split` llama a `SeriesLedger.detachGroup` y no anota nada; luego `SyncManager.rebase()` | `SPLIT` pasa a escribir decisiones de *separar* |
| El libro vive en `user-db`; el catálogo en `catalog-db`, reconstruible (`CatalogBuilder.regroup` con `replaceAll`); `CatalogSnapshot` solo vale con su `RULES_VERSION` | Subir esa versión invalida las fotografías con ids viejos y fuerza la reconstrucción |
| Constitución §4.2: la unión es siempre contra AniList, por id | No se añade ninguna vía automática nueva; las uniones del usuario siguen siendo decisión suya |

## 2. Arquitectura

```text
  fichas del catálogo ─┐
  enlaces de AniList ──┼──► [ Partition ]  función pura  ──► series = grupos de fichas
  reglas del usuario ──┘   (T006-T007) ▲                              │
        ▲                            │ restricciones                ▼
        │                       separar > unir            [ SeriesLedger ] caché local
   [ RuleStore ] (T004-T005)                                     ficha → id de serie
   decisiones con tiempo y lápida                          (tabla Ficha, T010)
        ▲                                                         │
        │ fusión conmutativa                                      ▼
   [ Sync v3 ] (T013-T014)◄── ficheros de otros equipos          filas del usuario siguen a su ficha
   ignora reglas/groups de versiones <3                    (UserRows.followLedger, progreso)
        ▲
   [ FichaId ] (T002-T003)  hash de fuente+slug, igual en todos los equipos
   [ Migración ] (T008-T009, T015, T017)  titles.json + libro viejo ─► RuleStore + ids nuevos, una sola vez
```

Componentes (una responsabilidad cada uno; **interno** salvo la sincronización):

| Componente | Responsabilidad | Reemplaza |
|---|---|---|
| `FichaId` (interno) | Id de ficha determinista y su comprobación de colisiones | Contador `newSeries` y `SeriesRegistry` |
| `RuleStore` / `Decision` (interno; viaja en sync) | Conjunto de decisiones del usuario con tiempo y lápida; fusión conmutativa e idempotente; lectura/escritura de `rules.json` | `TitleRules`, `titles.json`, `UserTitles.import`, `translateIds`, `fillFrom` |
| `Partition` (interno, puro) | De fichas + enlaces + reglas a grupos; restricciones duras de separar | `SeriesResolver.resolveSeries` y su `joinSharingKeys`, `SeriesDedupe`/`seriesKeyOf` por reglas |
| `SeriesLedger` (interno) | Caché `ficha → id de serie` sobre la tabla `Ficha`; id = menor id de ficha del grupo; seguir movimientos | `SeriesIds.assign`, `join`, `detach`, `detachGroup`, `splitAll`, `restoreBackupIfEmpty`, copia `series-ledger.json.gz` |
| `Migration` (interno, una vez) | Pasar `titles.json` y los ids antiguos al formato nuevo, con informe | — |
| `Sync v3` (externo: formato de fichero) | Qué viaja: decisiones (con lápidas), enlaces de AniList (con lápidas), favoritos, vistos, estados, progreso | `Data.titles`, `Data.groups`, diccionario `fichas`, `joinGroupsNow` |

**Decisión de mayor peso:** *el id de serie sigue siendo un `Long` local que las tablas y el progreso ya usan, pero deja de repartirlo un contador y de cruzar entre equipos: se deriva de las fichas.* Se descarta una reescritura de las tablas a clave por ficha (más limpia, pero toca ~40 ficheros y las claves primarias de `Record`/`FavoriteAV1`; sin ganancia para el objetivo). Con ello el cambio de esquema es nulo y el riesgo se concentra en tres piezas (reglas, agrupado, migración).

**Alternativa considerada:** conservar los ids de serie locales y solo filtrar al importar (la mitigación de la propuesta). Descartada por el usuario (spec §*Revisions*): no elimina la clase de fallo.

### 2.1 `Partition` en detalle (el algoritmo es parte del contrato)

Entrada: lista de fichas (con año), `enlaceAniList(ficha)`, conjunto de decisiones vigentes. Salida: lista de grupos, ordenada y estable.

1. **Restricciones:** cada decisión *separar(a,b)* vigente es un par prohibido. Un grupo nunca contiene un par prohibido.
2. **Aristas, en este orden fijo** (las fichas se ordenan por id; los empates se resuelven por él):
   1. *unir* del usuario, por marca de tiempo ascendente;
   2. misma fuente y misma base de slug (`x` / `x-latino`), con las condiciones de años actuales (`SeriesMatch.yearsFit`);
   3. mismo anime de AniList con las condiciones actuales (`JoinRules.sameShapePerSource`, `LinkEvidence.compatible`).
3. Cada arista se aplica solo si **la unión de sus dos grupos no contiene ningún par prohibido** (se comprueba al fundir, no solo al elegir). Si falla, se descarta esa arista.
4. No se consulta ningún id de serie previo ni ningún estado guardado.

Propiedades que se prueban: la salida solo depende del conjunto de entrada (no del orden de llegada ni del tiempo); separar gana a cualquier unión; las condiciones (2.2) y (2.3) dan la misma partición que hoy salvo por lo que hoy mantiene la regla 3.

### 2.2 Qué decide una acción del usuario (cómo se escribe cada gesto)

| Gesto (hoy) | Decisiones que escribe |
|---|---|
| «Unir» dos series (`mergeFichas`, `editFor withMerge`) | *unir(a,b)* con las fichas menores de cada serie y *quitar separar* para todos los pares entre ambas (como hoy `withMerge` quita separaciones) |
| «Separar» una ficha de su serie (`separate`, `separateAll`, `SPLIT`) | *separar(x, s)* para **cada** ficha `s` que tenía la serie en ese momento (≤ 17 hoy), más *quitar unir* de pares entre ambas partes |
| Elegir portada (`withCover`) | *portada(ficha menor de la serie, url)* |
| «Rehacer uniones» (`resetJoins`) | Lápida de todos los *unir* del usuario; las separaciones y portadas se conservan (como hoy) |

## 3. Interfaces y contratos

```text
FichaId.of(fuente, slug) -> Long                      // > 0, determinista, versión 1
FichaId.hex(Long) -> String(16)  /  parse(String) -> Long?
FichaId.collisions(fichas) -> List<(fichaA, fichaB)>   // vacío en datos reales; si no, se registra y la mayor por (fuente,slug) usa id con sal «\u0001»

Decision(kind: UNIR|SEPARAR|PORTADA, a: Long, b: Long?, value: String?, at: Long, by: String, state: SET|CLEARED)
  clave de identidad: (kind, min(a,b), max(a,b))        // portada: (PORTADA, a)
RuleStore.merge(local, remote) -> RuleSet               // por clave: gana mayor at; empate: SEPARAR > UNIR > CLEARED
  - conmutativa, asociativa, idempotente
  - una regla de versión < 2 no se acepta nunca
RuleStore.toJson()/parse(): {version:2, device, decisions:[{k,a,b,v,at,by,s}]}   // ids en hex

Partition.of(fichas, anilistOf, rules) -> List<Group>   // pura; Group = lista ordenada de fichas
SeriesLedger.apply(partition) -> Movements              // escribe Ficha.seriesId solo donde cambia; devuelve (ficha: idAntes -> idAhora)
SeriesLedger.idOf(fuente, slug) -> Long                 // el guardado o, si no hay fila, FichaId.of (insertIfAbsent)
```

- **Contrato de `merge`:** para cualesquiera conjuntos A, B, C: `merge(A,B) = merge(B,A)`, `merge(merge(A,B),C) = merge(A,merge(B,C))`, `merge(A,A) = A`.
- **Contrato de `Partition`:** `of(x) = of(permutación(x))`; para cualquier par prohibido `(a,b)`, `a` y `b` están en grupos distintos.
- **Contrato de la migración:** dado el estado antiguo, devuelve `(RuleSet, ids nuevos, informe)` sin escribir; la escritura es una operación aparte, en una transacción de `user-db` (todo o nada).
- **Contrato de ficheros ajenos (hostiles o corruptos):** al leer reglas de otro equipo se aplican los topes de la importación actual (hoy `MAX_IMPORT_KEYS` 20 000, `MAX_IMPORT_MEMBERS` 30, `MAX_IMPORT_SLUG` 400): como máximo 20 000 decisiones; `value` de 400 caracteres como máximo y portadas solo `https`; ids de 16 caracteres hexadecimales; solo fuentes que existen; versión conocida. Un fichero que no cumpla se rechaza **entero y sin efecto** y se registra. Un fichero ajeno no puede producir una decisión con `at` en el futuro lejano: se descarta toda marca de más de un día por delante del reloj local.
- **Contrato de sincronización:** una copia de versión < 3 solo aporta favoritos, vistos, progreso, estados y lápidas; `rules` y `groups` se descartan y se anota cuántos en el registro.

## 4. Datos y flujo

**Datos nuevos.** `rules.json` (privado de la app, junto al antiguo `titles.json`): decisiones de §3. Lápidas de enlaces de AniList en el `removed` de sincronización (`Removals`, clave `l/fuente:slug` → fecha). Informe de migración `backups/migracion-uniones-<fecha>.json` (uniones que desaparecen con sus fichas, reglas huérfanas, conteos antes y después).

**Datos que cambian de sentido.** `Ficha.seriesId`, `FavoriteAV1.seriesId` y `Record.seriesId`: mismo tipo y misma tabla, pero valores nuevos (derivados). `KaizenProgress`: claves `s:<id>#<n>` con los ids nuevos. `titles.json` se conserva renombrado (`titles.json.v1`) como copia.

**Flujo de una decisión:** gesto del usuario → `RuleStore` escribe la decisión con su marca → `CatalogBuilder.regroup` recalcula la partición → `SeriesLedger.apply` mueve los `seriesId` que cambian → `UserRows.followLedger` y el progreso siguen a su ficha → la decisión viaja en la siguiente sincronización.

**Flujo de una sincronización:** se bajan los ficheros de los otros equipos → se funden sus decisiones con `RuleStore.merge` (las anteriores a la versión 2 se descartan) → si cambió el conjunto vigente, se reagrupa → `rebase` de las lápidas como hoy.

**Migración (una vez, `Migration`, arranque de la 6.3.0):**
1. Condición: no existe `rules.json` y la marca `uniones_formato` no es 2.
2. Lee `titles.json` y la tabla `Ficha` (ids viejos → fichas de cada serie).
3. Construye las decisiones: cada separación de ids `(x,y)` → *separar* de todas las fichas de `x` con todas las de `y`; cada grupo de unión (sin repetidos) → *unir* encadenado por la ficha menor; cada portada de un id → *portada* de su ficha menor. Las reglas cuyo id no tiene ninguna ficha viva (107 hoy) van a `reglas-huerfanas.json` y no se aplican.
4. Calcula `Partition` con las decisiones y los enlaces actuales; construye el informe de diferencias.
5. En **una transacción de `user-db`**: reescribe `Ficha.seriesId`, ejecuta `UserRows.followLedger` y guarda la marca. Fuera de ella, el progreso (`rekey` y `migrateFichaKeys`) y el renombrado de `titles.json` (idempotentes). Si algo falla antes de la marca, la app arranca con los datos antiguos y lo registra.
6. Sube `RULES_VERSION` de la fotografía del catálogo para que se rehaga con los ids nuevos y llama a `SyncManager.rebase()`.

## 5. Estrategia de pruebas (por criterio de aceptación de la spec)

Nivel y qué simula. Salvo indicación, **pruebas JUnit de JVM** (`:app:testDebugUnitTest`); las que usan copias reales se saltan si `backups/` no existe (como `ReproUnionesTest`) y se ejecutan en el PC.

| # | Criterio de la spec | Nivel | Qué comprueba | Qué simula |
|---|---|---|---|---|
| 1 | Importar ficheros antiguos de la NAS en cualquier orden y 3 reinicios: 0 sospechosos, ninguna ficha cambia de serie | Integración (PC, datos reales) + Shield (etapa 6 del plan de equipos) | `Partition` + `Sync v3` sobre los ficheros de `backups/nas-despues-20261127`: `audit.py groups` = 0 | La NAS con ficheros locales; los reinicios como llamadas repetidas |
| 2 | Regresión con las copias reales: ninguna serie se une ni se parte (hoy 8 y 17 fichas) | Integración (PC) | `ReproUnionesTest` adaptado al código nuevo | — |
| 3 | Mismas decisiones en orden A,B y B,A, e importar dos veces | Propiedades (aleatorias, semilla fija) | Contratos de `RuleStore.merge` y de `Partition` | Conjuntos aleatorios de decisiones |
| 4 | Una separación y un fichero con la unión de esas fichas (antes o después) | Unitaria | `merge` y `Partition` con la unión más vieja y más nueva | Dos equipos con relojes desajustados |
| 5 | Mismos enlaces y decisiones en dos equipos: mismas series | Unitaria | Dos «equipos» con numeración y orden de fichas distintos dan la misma lista de grupos | Equipos como dos instancias con su propio libro |
| 6 | Migración conserva 303 favoritos, 6765 vistos, progreso y estados | Integración (PC, copia real) | Contrato de `Migration` con fakes de `user-db`: recuentos antes y después; ninguna fila perdida | Base en memoria con las filas de la copia |
| 7 | Una unión y una separación del usuario migran | Unitaria | `Migration.plan` con una regla de cada tipo | — |
| 8 | Informe con todas las uniones que desaparecen | Unitaria + integración | Contenido del informe sobre la copia real | — |
| 9 | Sin `FATAL`/`ANR`, reagrupado ≤ 68 s | Humo en PC (28 280 fichas en `Partition`, tiempo razonable) + **medida en la Shield** | Tiempo de `Partition` y de `SeriesLedger.apply`; en la TV, `debug.log` | — |
| 10 | Seis enlaces no se quitan dos veces | Unitaria + Shield | `linksToTake` con lápida: no acepta el enlace remoto si hay lápida ≥ su fecha | `Removals` local |
| 11 | `SPLIT` separa y se mantiene | Unitaria + integración | `AdbControlReceiver.split` escribe decisiones; tras importar el fichero antiguo, siguen separados | Fichero de grupos de prueba |
| 12 | Camino de vuelta documentado; restauración probada antes de migrar | Procedimiento (Shield, plan de equipos etapa 4) | Documento de verificación; restaurar copia desechable y comparar recuentos | — |
| 13 | Independencia del equipo (retrasos y orden distintos) | Propiedades | La partición no cambia con permutaciones y con relojes sesgados | Reloj inyectado |
| 14 | BRAVIA desde cero igual que la Shield | **Procedimiento** (plan de equipos etapa 9) | `audit.py groups` = 0 y listas de series equivalentes a igualdad de enlaces | — |

Pruebas añadidas aparte: vectores fijos de `FichaId` (cadenas conocidas → ids conocidos, también con tildes y caracteres no ASCII en el slug), 0 colisiones en las 28 280 fichas reales, `parse(hex(x)) = x`, y que **todo id producido es `> 0`**.
Se mantienen y adaptan las pruebas existentes de series, uniones y backup (`SourceTests`, `AnilistShareTest`, …); las que fijaban el comportamiento de la regla 3 cambian con su justificación escrita en el commit.

## 6. Secuencia y dependencias

```text
T001 Inventario ─┐
T002-T003 FichaId ──► T004-T005 RuleStore ──► T008-T009 Migration(plan puro) ──┐
      │                     │                                                    ├─► T015 Migración de arranque ──► T016 Regresión ──► T017 CONMUTACIÓN ──► T018 Retirada ──┬─► T020 Docs ──► T021 Cierre en el PC ──► T022-T025 Equipos 🔒
      └──► T006-T007 Partition ───────────────────────────────────────────────────┤                                                                        └─► T019 Herramientas
                       └──► T010 SeriesLedger caché ──────────────────────────────┤
              T011 Gestos del usuario ──► T012 SPLIT ──────────────────────────────┤
              T013 Lápidas de enlaces ──► T014 Sync v3 ────────────────────────────┘
```

T004 y T006 (y sus implementaciones) pueden hacerse en paralelo tras T003 (comparten solo los tipos). T010 necesita T007; T009 necesita T005 y T007; T011 a T014 necesitan T005 (y T010 para aplicar). **T017 es la única tarea que cambia el comportamiento de la app** y solo entra cuando T001 a T016 estén verdes y auditadas. T018 retira lo viejo después. Detalle por tarea en el apartado de tareas (fase `tasks`).

Aislamiento: la rama `main` está abierta por decisión del proyecto, y un `worktree` ya falló aquí al configurar Gradle (pendientes, «Compilar `6fa540b` solo»). Compensación: los commits son aditivos, no se instalan y T017 se publica solo con la verificación completa en el PC.

## 7. Riesgos y decisiones abiertas (ordenados)

| # | Riesgo | Disparador | Impacto | Mitigación / prueba que lo retira |
|---|---|---|---|---|
| R1 | La migración pierde o duplica datos del usuario (favoritos, vistos, progreso) | `Record` y `FavoriteAV1` tienen `seriesId` en su clave primaria; `UPDATE OR IGNORE` descarta filas que chocan | Alto, irreversible sin copia | Transacción única; ensayo en el PC con la copia real y recuentos (criterio 6); copia previa verificada y restauración probada antes de instalar (equipos, etapa 4); el informe lista los favoritos que se descartarían (`favoritesAboutToBeDropped`) |
| R2 | La partición nueva difiere de la de hoy en algo legítimo (no solo en las uniones erróneas) | Se quita la regla 3; se cambia el orden de aristas | Medio: series que dejan de estar unidas | Informe de diferencias sobre las dos copias reales (criterio 8); las aristas 2.2 y 2.3 reutilizan las funciones actuales (`slugBase`, `sameShapePerSource`, `LinkEvidence`), no se reescriben |
| R3 | Un código supone ids pequeños (formato, `Int`, JavaScript, JSON numérico) | Ids de 63 bits | Medio | Inventario previo (T001): ningún `toInt` sobre ids; JSON en hex; `#id` en `NotRecommended` es texto; prueba de que cada producto del libro es > 0 y cabe en `Long` |
| R4 | Relojes desajustados (la BRAVIA ya tuvo la hora mal en agosto) invierten una decisión | Marca de tiempo del reloj local | Medio | Marca `max(reloj, mayor vista + 1)`; en empate gana separar; criterio 13 con reloj inyectado |
| R5 | El progreso (`s:<id>#<n>`) y los estados no siguen a su serie tras partir una | Una serie que se separa deja progreso bajo el id viejo | Medio | `migrateFichaKeys` y `rekey` ya existen; prueba específica de partir y de unir (T010); revisar `ProgressMap` |
| R6 | Rendimiento de `Partition` con restricciones en la BRAVIA (2 GB) | 28 280 fichas, comprobación de pares al fundir | Medio | Pares prohibidos en un `HashSet`; grupos como listas ordenadas; medida de humo en el PC y en la Shield (criterio 9) |
| R7 | Una colisión de hash une dos fichas | Probabilidad ~2×10⁻¹¹ | Bajo | Comprobación al cargar el catálogo y sal determinista; prueba con colisión inyectada |
| R8 | Los ficheros de la NAS de otros equipos (BRAVIA con 6.2.22) siguen apareciendo | La BRAVIA sigue sincronizando hasta que se reinstale | Bajo | La versión 3 los ignora en lo que afecta a uniones; la NAS no se toca |
| R9 | El fallo no estuviera solo en esta vía (los seis enlaces) | Causa solo leída en el código | Medio | Lápida de enlaces (T013); criterio 10 en la Shield; la auditoría `groups` tras varios ciclos detectaría otra vía |
| R11 | Un fichero ajeno corrupto o hostil mete decisiones masivas, marcas futuras o ids inválidos | La carpeta de red es de escritura compartida | Medio | Topes y validación del §3 («ficheros ajenos»), rechazo entero sin efecto, marcas futuras descartadas; pruebas con ficheros corruptos y hostiles en T004 y T014 |
| R10 | Cambio grande en una sola conmutación | T017 | Alto si falla | T017 no se publica sin las tareas anteriores verdes y auditoría de conjunto; vuelta atrás = reinstalar 6.2.22 + restaurar copia (probada) |

Decisiones abiertas: **ninguna** que bloquee; las tres suposiciones de la spec (separaciones de ficheros antiguos, 107 reglas huérfanas, 31 portadas) están aprobadas y se aplican en T008-T009.
Se apuntan en `decisions.md`: id de 63 bits positivo; marca de Lamport; lápidas de enlaces con `Removals`; id de serie = menor id de ficha.

## Rollback

Reinstalar la 6.2.22 (`install -r -f`, conserva los datos) **no basta**: los `seriesId` ya serían los nuevos y `titles.json.v1` nombraría ids que ya no existen (las reglas no actuarían). La vuelta atrás completa es: reinstalar la 6.2.22 y **restaurar la copia previa verificada** (con validación propia y probada antes, ver plan de equipos etapa 4), y devolver `titles.json.v1` a `titles.json`. Hasta que T017 no se publique, no hay nada que revertir en ninguna tele.

## Tasks
<!-- generated by tasks on 2026-11-28; IDs are stable, do not renumber -->

Convenciones: «Prueba X» = `./gradlew --no-daemon :app:testDebugUnitTest --tests "app.kaizen.<paquete>.X"`; el **rojo** de una tarea de prueba es que falle por «clase o función inexistente» (no por otro motivo). AC = criterio de aceptación de la spec, numerados 1 a 14 en el orden de la tabla del §5. El riesgo es el **pronóstico por rutas** de `rsc risk` (tier 1 para todo el código, 0 para documentos); `implement` lo recalcula sobre el diff real. Todas las tareas de código pasan además `ship.js check` y la auditoría independiente por lote (reglas del usuario), sea cual sea el tier. **Ninguna tarea instala ni escribe en un equipo hasta que el usuario avise**: T022 a T025 quedan aparcadas por esa orden, y antes de pedir cada validación se redacta su **plan por pasos** (componente, versión de destino, equipo, efecto, copia previa y cómo revertir).

| ID | [P] | Task | Done-check | Depends-on | Trace | Risk |
| --- | --- | --- | --- | --- | --- | --- |
| T001 |  | Inventariar todo uso del id de serie que suponga un tamaño o un formato (Int, texto, JSON, comparación `> 0`) y anotar el resultado | `grep -rn "seriesId.toInt\|seriesIdOf(.*).toInt" app/src/main` vacío y `docs/wiki/sdd/progress/uniones-portables.md` con la tabla «uso → seguro con 63 bits sí/no», sin ningún «no» sin tarea | — | AC6 | 0 |
| T002 | [P] | Escribir `FichaIdTest`: vectores fijos (con tildes y caracteres no ASCII en el slug), id `> 0`, ida y vuelta hexadecimal de 16 caracteres, colisión inyectada, 0 colisiones en las 28 280 fichas reales (se salta sin `backups/`) | Prueba `source.FichaIdTest` **falla** por clase inexistente | — | AC5, AC12 | 1 |
| T003 |  | Implementar `FichaId` (SHA-256 de `fuente`+`0x00`+`slug`, 8 bytes, bit de signo a 0, sal determinista en colisión, comprobación al cargar el catálogo) | Prueba `source.FichaIdTest` verde y, con `REPRO_DIR=backups/tv-2026-11-28`, 0 colisiones | T002 | AC5, AC12 | 1 |
| T004 | [P] | Escribir `RuleStoreTest`: `merge` conmutativo, asociativo e idempotente (aleatorio, semilla fija); desempate separar > unir > quitar; lápida más nueva gana; versión < 2 rechazada; marca de Lamport; JSON con ids en hexadecimal; **ficheros ajenos corruptos u hostiles** (más de 20 000 decisiones, valor de más de 400 caracteres, id no hexadecimal, fuente desconocida, marca a más de un día en el futuro, versión desconocida): se rechazan enteros y sin efecto | Prueba `source.RuleStoreTest` **falla** por clase inexistente | — | AC3, AC4, AC12 | 1 |
| T005 |  | Implementar `Decision`, `RuleSet` y `RuleStore` (fusión, marca de Lamport, lectura y escritura atómica de `rules.json`, con los topes y la validación de ficheros ajenos del §3) | Prueba `source.RuleStoreTest` verde (incluye 10 000 conjuntos aleatorios y los casos corruptos y hostiles) | T003, T004 | AC3, AC4, AC12 | 1 |
| T006 |  | Escribir `PartitionTest`: independencia del orden de entrada, separar gana a cualquier unión, mismas condiciones de años y de forma que el agrupador actual, dos «equipos» con numeración distinta dan los mismos grupos, humo con 28 280 fichas | Prueba `source.PartitionTest` **falla** por clase inexistente | T005 | AC3, AC4, AC5, AC12 | 1 |
| T007 |  | Implementar `Partition` (restricciones duras al fundir, aristas en orden fijo; reutiliza `SeriesMatch`, `JoinRules` y `LinkEvidence`) | Prueba `source.PartitionTest` verde y el humo con 28 280 fichas en menos de 10 s en el PC | T006 | AC3, AC4, AC5, AC12 | 1 |
| T008 |  | Escribir `MigrationTest`: conteos con fakes (separaciones por ficha, uniones sin repetidos, portadas, reglas huérfanas a fichero aparte, informe de uniones que desaparecen) y caso real con `backups/tv-2026-11-28` (303 favoritos, 6765 vistos, 323 separaciones, 14 uniones, 31 portadas, 107 huérfanas) | Prueba `source.MigrationTest` **falla** por clase inexistente | T005 | AC6, AC7, AC8 | 1 |
| T009 |  | Implementar `Migration.plan` (función pura: estado antiguo a decisiones, ids nuevos e informe; no escribe nada) | Prueba `source.MigrationTest` verde, incluido el caso real | T007, T008 | AC6, AC7, AC8 | 1 |
| T010 |  | Implementar `SeriesLedger.apply(partition)` sobre la tabla `Ficha` (id = menor id de ficha; solo escribe lo que cambia; `idOf` devuelve el guardado o el id de ficha), con pruebas primero: unir, separar, filas de favoritos y vistos y progreso que siguen a su ficha, filas que chocan registradas | Prueba `source.SeriesLedgerApplyTest` roja antes y verde después; `UserRows.followLedger`, `KaizenProgress.rekey` y `migrateFichaKeys` sin cambios de contrato | T007 | AC6, AC12 | 1 |
| T011 |  | Implementar `UserDecisions` (gesto a decisiones: unir, separar de todas las fichas de la serie, portada, rehacer uniones), con pruebas primero | Prueba `source.UserDecisionsTest` roja antes y verde después; cada gesto del §2.2 tiene su caso | T005, T010 | AC3, AC4, AC11 | 1 |
| T012 |  | Escribir las decisiones de `SPLIT` (`UserDecisions.splitGroups`, sin cablear todavía), con pruebas primero | Prueba `source.SplitDecisionsTest` roja antes y verde después: tras `splitGroups` y tras importar un fichero con la unión antigua, los grupos siguen separados | T011 | AC4, AC11 | 1 |
| T013 | [P] | Añadir la lápida de enlaces de AniList: `Removals.linkKey`, `linksToTake` que no acepta un enlace remoto con lápida igual o más nueva, y los puntos donde se quita un enlace (`clearAutoLink`, «dudosos») que la anotan; funciones nuevas, sin cablear, con pruebas primero | Prueba `source.AnilistShareTest` ampliada, roja antes y verde después: tras quitar un enlace y recibirlo otra vez, no vuelve | T001 | AC10 | 1 |
| T014 |  | Sincronización versión 3: `KaizenBackup.Data` con `rules`, sin `groups` ni `titles`; decodificar versiones anteriores ignorando sus reglas y grupos (se cuenta en el registro) pero importando favoritos, vistos, progreso, estados y lápidas; fusión con `RuleSet.merge`; un fichero corrupto o de versión desconocida no cambia nada | Prueba `commons.KaizenBackupV3Test` roja antes y verde después: un fichero antiguo de la NAS no cambia las decisiones, uno corrupto u hostil tampoco, y el nuevo sí | T005, T013 | AC1, AC4 | 1 |
| T015 |  | Orquestar la migración de arranque: transacción única de `user-db`, marca `uniones_formato=2`, informe en `backups/`, `titles.json` a `titles.json.v1`, subida de `RULES_VERSION`, `SyncManager.rebase()`; si falla antes de la marca, la app arranca con los datos antiguos y lo registra | Prueba `source.MigrationRunTest` (fakes de `user-db`): éxito, fallo a medias, segundo arranque idempotente y la línea de registro con el resumen de las reglas huérfanas | T009, T010, T014 | AC6, AC7, AC8, AC9 | 1 |
| T016 |  | Prueba de regresión con datos reales: `ReproUnionesTest` sobre el código nuevo, con los dos ficheros de la NAS en los dos órdenes y tres «reinicios» | `REPRO_DIR=backups/tv-2026-11-28 …`: ninguna serie se une ni se parte (0 movimientos, hoy 8), y la propia prueba escribe el estado simulado como carpeta de copia (`kaizen-backup-*.json` con `groups` y `anilist-links.json.gz`) en `tmp_calidad/repro-AAAAMMDD/`, de modo que `python tools/audit/audit.py groups tmp_calidad/repro-AAAAMMDD` da 0 sospechosos | T007, T009, T014 | AC1, AC2 | 1 |
| T017 |  | **Conmutación** (único cambio de comportamiento): `CatalogBuilder.writeCatalog` con `Partition` y `SeriesLedger.apply`; gestos de `CardMenu`, `SeriesDetailScreen`, `SeriesDialog`, `LibraryDialog`, `LibrarySettings` y `CatalogMenu` sobre `UserDecisions`; `SPLIT` sobre `splitGroups`; `SyncManager` y `KaizenBackup` en versión 3; lápidas de enlaces cableadas; migración en el arranque (`App.kt`); `MergeProposals`, `Catalog.siblingFichas`, las portadas de `AnimeSource`, `SeriesDedupe`/`seriesKeyOf` y el recuento de reglas huérfanas de `SeriesIds.load` sobre las decisiones; versión 6.3.0 (`versionCode` 266) | `ship.js check` limpio (pruebas y compilación `assembleTv`); T016 sigue en verde; `grep -rn "UserTitles\.\|TitleRules\|SeriesResolver.resolveSeries" app/src/main` solo encuentra ficheros que T018 retira | T010, T011, T012, T013, T014, T015, T016 | AC1 a AC12 | 1 |
| T018 |  | Retirar lo viejo: `TitleRules`, `translateIds`, `fillFrom`, `UserTitles.import`, regla 3 de `SeriesResolver`, `joinGroupsNow`, `SeriesLedger.join`/`detach`/`detachGroup`/`splitAll`, `restoreBackupIfEmpty`, `series-ledger.json.gz`, `SeriesDedupe` por reglas y las rutas viejas de `MergeProposals`, `Catalog.siblingFichas` y las portadas de `AnimeSource`; adaptar las pruebas con la razón en el commit | `python tools/audit/code_graph.py dead` y `unused` sin hallazgos nuevos; `ship.js check` limpio; `grep -rn "TitleRules\|translateIds\|joinGroupsNow" app/src/main` vacío | T017 | AC1, AC2 | 1 |
| T019 | [P] | Adaptar las herramientas: `audit.py groups` y `unions` al formato nuevo, comprobar que `make-catalog-seed.py` y `make-links-seed.py` siguen válidos (formato neutro) y documentar `ReproUnionesTest` y los cambios en `tools/README.md` | `python tools/audit/audit.py groups backups/tv-2026-11-28 --out tmp_calidad/g` termina y escribe el informe; `grep -c "ReproUnionesTest" tools/README.md` es al menos 1 | T017 | AC1, AC13 | 1 |
| T020 |  | Documentar: `log.md` (hallazgo, mecanismo, decisiones), `architecture.md` y `CODEBASE-MAP.md` (qué es un id y dónde viven las reglas), `control-por-adb.md` (`SPLIT` escribe decisiones), `pendientes.md`, índice y réplica | `node tools/basic-memory/sync_docs.js` con 0 errores y `grep -n "titles.json" docs/wiki/architecture.md` sin descripción obsoleta | T018, T019 | AC14 | 0 |
| T021 |  | Cierre en el PC: `ship.js check` limpio, auditoría de conjunto (`auditor-bee`), `verify` en modo cierre y `review` de cierre contra la spec | `docs/wiki/sdd/verifications/uniones-portables-AAAA-MM-DD.md` con cada criterio, su medida y «APROBADO» de la auditoría | T018, T019, T020 | AC1 a AC12 | — |
| T022 | 🔒 | **Copia previa y prueba de restauración en la Shield** (plan de equipos, etapa 4): `tv.js backup --confirm` y restaurar una copia desechable con validación propia (la regla §5.2 de la constitución se entiende como «no restaurar ante un `datos borrados` sin diagnosticar», aclarado por el usuario el 28-nov, ver `decisions.md`); comparar recuentos | Informe en `backups/` con recuentos iguales antes y después de restaurar; el usuario valida | T021 | AC14 | — |
| T023 | 🔒 | **Instalar y migrar en la Shield** (etapa 5): aviso previo, publicar e instalar con `tv.js deploy`, primer arranque con migración | `debug.log` con «uniones migradas» y los conteos de T009; sin `FATAL` ni `ANR`; 303 y 6765 intactos | T022 | AC6, AC7, AC8, AC9 | — |
| T024 | 🔒 | **Verificar en la Shield** (etapa 6): `audit.py groups` a 0, tres reinicios, importar los ficheros de la NAS con `IMPORT`, `SPLIT` de prueba, reagrupado de 68 s o menos, los seis enlaces no se quitan dos veces, y comprobación manual con el mando de las pantallas que toca T017 (foco y navegación sin cambios) | Informe de verificación con cada medida; el usuario decide si se sigue | T023 | AC1, AC9, AC10, AC11, AC12 | — |
| T025 | 🔒 | **BRAVIA desde cero** (etapas 7 a 10): `push --force` de `kaizen-sources` con copia previa del repositorio, release, desinstalar y reinstalar, variantes A y B, comparación con la Shield | `audit.py groups` a 0 en la BRAVIA y misma lista de series que la Shield a igualdad de enlaces | T024 | AC13 | — |

### Interfaces por tarea (solo donde hay contrato entre tareas)

**T005 — Interfaces**
- Consumes: `FichaId.of(fuente: String, slug: String): Long` (T003, siempre `> 0`).
- Produces: `Decision(kind: Kind /*UNIR|SEPARAR|PORTADA*/, a: Long, b: Long?, value: String?, at: Long, by: String, state: State /*SET|CLEARED*/)`; `RuleSet.merge(other: RuleSet): RuleSet`; `RuleSet.active(): List<Decision>` (las `SET` ganadoras por clave `(kind, min(a,b), max(a,b))`); `RuleSet.stamp(now: Long): Long` = `max(now, maxAt + 1)`; `RuleStore.load(): RuleSet`; `RuleStore.update((RuleSet) -> RuleSet): Boolean` (escritura atómica); JSON `{ "version": 2, "device": "<id>", "decisions": [ { "k": "u|s|p", "a": "<hex16>", "b": "<hex16>|null", "v": "<texto>|null", "at": <long>, "by": "<id>", "s": 1|0 } ] }`.

**T007 — Interfaces**
- Consumes: `RuleSet.active()` (T005); `anilistOf: (fuente: String, slug: String) -> Long?` (enlaces aplicados); `FichaInput(fuente: String, slug: String, year: Int?)`.
- Produces: `Partition.of(fichas: List<FichaInput>, anilistOf: (String, String) -> Long?, rules: RuleSet): List<List<FichaInput>>`, cada grupo ordenado por `FichaId` y la lista ordenada por el menor id; propiedad `of(x) == of(permutación(x))`; para todo par `SEPARAR` activo `(a,b)` no existe grupo que contenga ambos.

**T009 — Interfaces**
- Consumes: `LegacyState(titles: String /*titles.json antiguo*/, fichasBySeries: Map<Long, List<Pair<String, String>>>, favorites: Int, records: Int)`; `Partition.of` (T007).
- Produces: `Migration.plan(legacy: LegacyState, links: (String, String) -> Long?, now: Long): MigrationPlan(decisions: RuleSet, newSeriesIdOf: Map<Pair<String, String>, Long>, dropped: List<DroppedUnion>, orphanRules: List<String>, counts: Counts)`; sin efectos laterales.

**T010 — Interfaces**
- Consumes: `Partition.of` (T007); tabla `Ficha(fuente, slug, seriesId, …)`; `UserRows.followLedger()`; `KaizenProgress.rekey(resolve: (Long) -> Long)` y `migrateFichaKeys(seriesOf: (String, String) -> Long)`.
- Produces: `SeriesLedger.apply(groups: List<List<FichaInput>>): Movements` (`Map<Pair<String, String>, Pair<Long /*antes*/, Long /*ahora*/>>`); `SeriesLedger.idOf(fuente: String, slug: String): Long` (el guardado o `FichaId.of`, con `insertIfAbsent`); invariante: tras `apply`, el `seriesId` de cada ficha es el menor `FichaId` de su grupo.

**T011 — Interfaces**
- Consumes: `RuleStore.update` (T005); `SeriesLedger.fichasOfSeries(id: Long): List<Pair<String, String>>` (T010).
- Produces: `UserDecisions.merge(a: Ficha, b: Ficha)`, `separate(x: Ficha, from: Ficha)`, `separateAll(fichas: List<Ficha>)`, `cover(series: Ficha, url: String?)`, `resetJoins()`; cada una escribe las decisiones de §2.2 y devuelve `Boolean` (guardado), como el actual `UserTitles.update`.

**T014 — Interfaces**
- Consumes: `RuleSet.merge` (T005); `Removals.linkKey(ficha: String): String = "l/$ficha"` (T013).
- Produces: `KaizenBackup.Data(version = 3, rules: String /*RuleStore.toJson*/, …)` sin `groups` ni `titles`; `KaizenBackup.decode(text): Data?` acepta versiones 1 a 3; `merge(data)` ignora `rules` y `groups` de versión menor que 3 y registra «reglas ajenas de versión N ignoradas: k».

**T012 — Interfaces**
- Consumes: `UserDecisions.separate` y `RuleStore.update` (T011, T005).
- Produces: `UserDecisions.splitGroups(groups: List<List<Pair<String, String>>>): Int` (cuántos grupos separó; escribe *separar* entre las fichas de cada par de partes y *quitar unir* entre ellas); la acción `SPLIT` la llama en T017.

**T013 — Interfaces**
- Consumes: `Removals` (`commons/sync/Removals.kt`), `AnilistShare.linksToTake`, `AnimeFuenteDao.clearAutoLink`.
- Produces: `Removals.linkKey(ficha: String): String = "l/$ficha"`; `Removals.noteLinkRemoved(ficha: String, at: Long)`; `AnilistShare.linksToTake(remote: List<AnimeFuente>, local: Map<Pair<String, String>, AnimeFuente>, removedAt: Map<String, Long>): List<AnimeFuente>` que **omite** un enlace remoto si `removedAt[linkKey("fuente:slug")] >= remote.fecha`.

**T015 — Interfaces**
- Consumes: `Migration.plan` (T009), `SeriesLedger.apply` (T010), `RuleStore.update` (T005), `KaizenBackup`/`SyncManager.rebase` (T014).
- Produces: `MigrationRun.runIfNeeded(): Outcome` con `Outcome` = `Migrated(counts: Counts)` | `Skipped` | `Failed(reason: String)`; idempotente; deja `titles.json.v1` y la marca `uniones_formato=2` solo si todo salió bien.

## Review Workload Forecast

| Dimension | Forecast | Why |
| --- | --- | --- |
| Estimated changed lines | ≈ 4 500 añadidas y ≈ 1 200 retiradas (pruebas ≈ 45 %) | 7 componentes nuevos con pruebas, cableado de ≈ 12 ficheros, retirada del código viejo |
| Files / areas | ≈ 20 de producción y ≈ 14 de prueba, en `source/`, `commons/`, `commons/sync/`, `control/`, `tv/ui/`, `tools/` y `docs/` | Un tipo nuevo por responsabilidad; la conmutación toca la pantalla y la sincronización |
| Risk | tier máximo **1** por rutas (0 en documentos); 0 tareas de tier 2 | `rsc risk` por rutas no ve el contenido: la migración de datos del usuario (T015) y la conmutación (T017) llevan además auditoría independiente por las reglas del usuario y revisión de conjunto en T021 |
| Suggested delivery | **autochain**: un commit por tarea, auditoría por lote de 2 a 4 tareas, T017 aislada | Muy por encima del presupuesto de 400 líneas por entrega; los commits son aditivos hasta T017 y no se instalan |

_Generated by tasks on 2026-11-28._
