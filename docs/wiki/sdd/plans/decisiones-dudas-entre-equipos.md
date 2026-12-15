---
type: plan
title: Plan — Las decisiones sobre las dudas de AniList viajan entre equipos
description: "CÓMO se consigue lo que fija la especificación decisiones-dudas-entre-equipos: registro de decisiones por ficha y anime, fichero compartido propio, protección de los escritores automáticos, aplicación con recuento previo y limpieza de los «no» antiguos."
tags: [sdd, plan, anilist, dudas, sincronizacion]
timestamp: 2026-12-15T13:00:00Z
topic: sdd
slug: decisiones-dudas-entre-equipos
status: draft
---

# Plan — Las decisiones sobre las dudas de AniList viajan entre equipos

> Slug: `decisiones-dudas-entre-equipos` · Spec: [decisiones-dudas-entre-equipos](../specs/decisiones-dudas-entre-equipos.md) (aprobada el 15-dic, 28 criterios) · Constitución: [constitution](../constitution.md)
> Código leído para este plan: `AnimeFuente.kt`, `FichaTable.kt` (`AnimeFuenteStore`), `AnilistReview.kt`, `AnilistShare.kt`, `AnilistLinksBackup.kt`, `Removals.kt`, `SyncManager.kt`, `UserDB.kt`.

## 0. Restricciones globales (literales, valen para toda tarea)

- **Ningún dato de ningún equipo se toca sin su validación expresa.** Instalar en un equipo, activar la aplicación de decisiones recibidas y eliminar los «no» antiguos son tres actos distintos, cada uno con copia verificada previa, recuento previo y una orden propia del usuario (spec, criterios 18 y 20; reglas del usuario, §2).
- **Cada commit deja `:app:assembleTv` y `:app:testDebugUnitTest` en verde.** Hasta T6 la app solo cambia de comportamiento donde ya existan registros de decisión propios; los ajenos no cambian ningún enlace hasta que se encienda el interruptor (T6).
- **El fichero de enlaces actual (`kaizen-anilist-enlaces.json.gz`, versión 1) no cambia de formato ni de contenido.** Las versiones anteriores siguen sincronizando favoritos, vistos y «sí» por él (criterios 9 y 15).
- **Las decisiones nuevas viajan en un fichero propio: `kaizen-anilist-decisiones.json.gz`** (versión 1 de su propio formato). Un nombre que ninguna versión anterior lee, reescribe ni borra.
- **Clave de una decisión: ficha (`fuente`, `slug`) + anime (`anilistId`).** Veredictos: `si`, `no`, `deshecho`. Valen los ids de ficha ya existentes (`FichaId`, igual en todos los equipos).
- **La fecha de una decisión es la del momento en que se tomó y no se re-estampa nunca** al reenviarla (criterio 14). Cada equipo guarda además, **una sola vez y solo en local**, la hora en que vio por primera vez esa decisión (`vista`); la **fecha efectiva** es la fecha si no supera `vista` y `vista` si la supera. Límite aceptado: dos equipos pueden fijar `vista` distintas para una fecha futura y resolver de forma distinta hasta que otra decisión posterior las iguale (se anota en §7).
- **Resolución de conflictos (spec, Behaviour y criterios 3, 4, 16, 17, 27):** por ficha y anime; se ordena por (fiable, fecha efectiva): una decisión con fecha fiable gana siempre a una sin ella y, entre iguales, la más reciente; empate «sí» contra «no»: gana «no»; empate «deshecho» contra decisión: gana «deshecho»; dos decisiones contrarias sobre la misma ficha y el mismo anime, sin fecha fiable ninguna: la ficha vuelve a ser duda y no se pisa ninguna. Una fecha es **fiable** solo si la grabó una versión nueva al decidir; las de filas existentes antes de actualizar y las de fecha 0 no lo son.
- **«Deshecho» no caduca** (criterio 28). No se usan las lápidas de `Removals` para esto: caducan a los 90 días (`MAX_AGE`) y se indexan por ficha, no por ficha y anime. Desviación de la decisión del 1-dic («no se crea un mecanismo nuevo») y de la regla de la constitución §4.5: **aceptada por el usuario el 15-dic** («si» tras el análisis) y registrada en `decisions.md`.
- **Ningún escritor automático aplica un anime rechazado ni nada sobre una ficha con «no» o marcada «por decidir»** (criterios 19 y 20): lo garantiza **un único punto de paso** por el que pasa toda escritura de enlaces con origen automático (§2), no una lista de escritores.
- **Migración de Room 8 → 9 sin perder ningún dato** (criterio 26); se verifica con `tools/audit/check_migration.py` y se exporta el esquema nuevo.
- **Nada de datos propios en el repositorio** (IPs, usuario, claves). Los recuentos medidos se citan, las copias de `backups/` no se versionan.
- **Los «no» antiguos no viajan, nunca**; ni siquiera como «por decidir».
- **Un «no» nuevo no deja en la ficha una fila de usuario sin anime** (esa es la forma del «no» antiguo y bloquea al emparejado): la decisión vive en el registro y la fila de enlace queda como automática «sin resultado, rechazado» para que el emparejado pueda proponer otro anime.

## 1. Contexto y restricciones

- **Modelo actual:** una fila de enlace por ficha, en las columnas de enlace de `FichaRow` (acceso por `AnimeFuenteDao`). Un «no» es una fila `SIN_RESULTADO` / `usuario` / `manual` con `anilistId = null`: no recuerda qué anime se rechazó (spec §Problema; 0 de 193 lo tienen).
- **`AnilistReview.decide` decide por serie**: escribe la misma fila en todas las fichas de la serie. La spec fija que la decisión vale **por ficha**; el registro nuevo se escribe por ficha, una por cada ficha de la serie decidida.
- **`AnilistShare` solo exporta `APLICADO` con fecha > 0** y toma lo ajeno solo en fichas sin fila o con una automática sin aplicar (o con fecha 0). Por eso un «sí» ajeno no se toma si ya hay un automático aplicado al mismo anime (causa de los 88, criterio 22).
- **El fichero de enlaces lo reescribe entero cualquiera**, sin bloqueo (lectura, mezcla, escritura): dos equipos a la vez pueden pisarse (criterio 23). Se acepta y se corrige por convergencia.
- **Versión anterior de la app:** `AnilistLinksBackup.usable()` exige `version == 1`; una versión anterior que reescribe el fichero deja solo lo suyo. De ahí el fichero aparte.
- **Constitución y reglas del proyecto:** pruebas unitarias en verde, base de datos fuera del hilo principal, instalación con `-f`, copia verificada antes de tocar datos de un equipo.

## 2. Arquitectura

```text
 decide / undo (pantalla de revisión)
        │ escribe
        ▼
 ┌─────────────────┐   lee/escribe   ┌──────────────────────────┐
 │ DecisionStore   │◄───────────────►│ DecisionShare            │──► kaizen-anilist-decisiones.json.gz
 │ (tabla Room,    │                 │ (fichero compartido,     │    (carpeta de red / WebDAV)
 │  UserDB v9)     │                 │  unión por clave+fecha)  │
 └───────┬─────────┘                 └──────────────────────────┘
         │ decisiones efectivas                 ▲
         ▼                                      │ la llama SyncManager.now (tras AnilistShare)
 ┌─────────────────┐  plan de cambios  ┌────────┴─────────┐
 │ DecisionRules   │──────────────────►│ DecisionApply     │──► enlaces (AnimeFuenteDao) + CatalogBuilder.regroup()
 │ (puro, sin I/O) │                   │ (recuento previo, │
 └───────▲─────────┘                   │  interruptor)     │
         │ consulta                    └───────────────────┘
 ┌───────┴─────────┐
 │ DecisionGuard   │◄── AnilistSync (emparejado), AnilistReview.accept / adoptions,
 │ (puro)          │    JoinRules.completions, AnilistShare.linksToTake, pending()
 └─────────────────┘
 OldRejections (limpieza local, solo con orden expresa): lee/borra filas de «no» antiguo, marca la ficha «por decidir».
```

| Componente | Responsabilidad única | Interno / externo |
| --- | --- | --- |
| `DecisionStore` | Guarda las decisiones locales (ficha, anime, veredicto, fecha, fiable) y las marcas «por decidir». | Interno (Room) |
| `DecisionRules` | Dado el conjunto de decisiones de una ficha (propias y recibidas) devuelve la decisión efectiva y el empate/contrario sin fecha fiable. Puro, sin tiempo ni I/O: recibe el reloj. | Interno |
| `DecisionShare` | Lee el fichero compartido, une con lo local por clave (gana la fecha más reciente, con las reglas de §0), escribe solo si lo local trae algo que el servidor no tiene. | Frontera (carpeta compartida) |
| `DecisionApply` | Convierte decisiones efectivas en cambios de enlace (poner, quitar, devolver a duda) y calcula antes cuántas series cambiarían sin escribir nada. Lo ejecuta solo si el interruptor está activo. | Interno |
| `DecisionGuard` | Filtra toda escritura automática de enlaces en un único punto (`AnimeFuenteStore`): descarta el anime rechazado y degrada «aplicado» a duda en las fichas con «no» o «por decidir». | Interno |
| `OldRejections` | Cuenta (sin tocar) y, con orden expresa, elimina los «no» antiguos del equipo y marca sus fichas «por decidir». | Interno, orden por ADB |

**La decisión que más pesa: registro nuevo propio en lugar de ampliar las filas de enlace o las lápidas.**
- *Por qué no las filas de enlace:* una fila por ficha no puede guardar varios «no» (criterio 21) ni el anime rechazado, y su fecha de recepción se pisa al guardarla (hoy `fecha = now`), así que no sirve para fechas fiables (criterios 14 y 16).
- *Por qué no `Removals`:* caduca a los 90 días y se indexa por ficha, y el criterio 28 exige que «deshecho» no resucite pasado ese plazo.
- *Alternativa descartada:* poner todo en `kaizen-anilist-enlaces.json.gz` con la versión 2. Las versiones anteriores descartarían el fichero entero (`usable()` exige la versión 1) o lo reescribirían sin los «no»: rompe los criterios 9 y 15.
- *Coste aceptado:* dos escrituras al decidir (la fila de enlace de siempre, para que la app y las versiones anteriores sigan funcionando igual, más el registro) y un fichero compartido más.

**El «sí» sigue por el camino de siempre y además deja registro.** Así las versiones anteriores lo reciben por el fichero de enlaces y las nuevas por el de decisiones, que manda donde hay conflicto (criterio 22).

**Un único punto de paso en lugar de una lista de escritores.** Toda escritura de enlaces con origen automático (`put`, `insertIfAbsent`) pasa por `AnimeFuenteStore`; ahí se aplica `DecisionGuard`. Así quedan cubiertos los escritores que el auditor encontró y los que aún no existan: el emparejado (`AnilistSync`), `AnilistReview.accept`, `adoptions` y `discard`, `JoinRules.completions`, `AnilistShare.linksToTake`, `AnilistSeed.seedIfEmpty`, **`CatalogBuilder.saveSeedLinks`** y **`AnilistLinksBackups.restoreMissing`** (sin llamadores hoy, pero resucitaría «no» antiguos limpiados). Las escrituras con origen usuario (`decide`, `undo`, `DecisionApply`) no pasan por la guardia. La tarea T5 lo prueba con una escritura automática de cada tipo contra una ficha rechazada y con una búsqueda en el repositorio de cualquier otro acceso a la tabla de enlaces.

## 3. Interfaces y contratos

```text
DecisionRecord(fuente, slug, anilistId, veredicto: SI|NO|DESHECHO, fecha: Long, fiable: Boolean, vista: Long)
  clave = (fuente, slug, anilistId, veredicto): los lados contrarios de una misma ficha y anime conviven
  `vista` es local: no se exporta ni se reenvía, y no se cambia una vez fijada
  invariantes: fecha ≥ 0; fiable = false si fecha = 0; fecha efectiva = min(fecha, vista)

DecisionRules.effective(records: List<DecisionRecord>) -> Effective   // sin `now`: la hora de vista (`vista`) ya acota las fechas futuras
  Effective = {
    link: anilistId?                      // el «sí» vigente de la ficha, si lo hay
    rejected: Set<anilistId>              // «no» vigentes
    undecided: List<Contested>            // pares contrarios, mismo anime, sin fecha fiable: vuelven a ser duda
  }
  - por (ficha, anime): orden (fiable, fecha efectiva) y, a igualdad, DESHECHO > NO > SI
  - `undecided`: solo si ambos lados contrarios son no fiables (red de seguridad del criterio 16; con los «no» antiguos sin viajar no ocurre en uso normal, y se prueba solo en la unidad pura)
  - dos «sí» a animes distintos: el más reciente es el vigente (criterio 17)
  - idempotente y sin efectos laterales

DecisionStore.put(records) / all() / forFicha(fuente, slug)
  - put no re-estampa fechas ni rebaja `fiable`; fija `vista` solo la primera vez que ve la decisión
  - marca «por decidir» (REVISAR, sin anime, solo local): setNeedsDecision(fichas) / needsDecision(ficha)

DecisionShare.run(store: RemoteStore, local: DecisionStore, now) -> Result
  - fichero ausente: se crea con lo propio. Error de lectura, fichero corrupto o versión desconocida: **no se escribe nada** y se registra (no se sobrescribe lo ajeno ante un fallo transitorio)
  - une por clave; escribe solo si lo local trae una clave o una fecha que el servidor no tiene
  - tras escribir no relee: si otro equipo escribió a la vez y se perdió algo, la próxima sincronización lo vuelve a subir (criterio 23)
  - los «deshecho» no se purgan nunca; ni las decisiones de fichas que este equipo no conoce (criterio 25)
  - formato: versión propia; rechaza ficheros con versión desconocida sin tocarlos

DecisionApply.plan(effective por ficha, enlaces actuales) -> Plan(cambios, series que cambian de grupo)
DecisionApply.execute(plan)  // solo con el interruptor activo; relee cada fila dentro de la transacción y salta (y anota) la que cambió desde que se planeó
  - «no» a X sobre una ficha con X aplicado: se quita el enlace y la fila queda automática «rechazado»; si el emparejado propone otro anime Y, sale como duda
  - `undecided` (par contrario sin fecha fiable, criterio 16): se quita el enlace aplicado de esa ficha y queda como duda automática de ese anime (nivel «contrario», puntuación mínima de duda); no se pisa ninguna decisión
  - «deshecho» de un «sí» o de un «no» sobre X: la ficha pasa a duda de X (fila automática pendiente, nivel «deshecho», con puntuación mínima de duda); el receptor no necesita saber qué había antes
  - se levanta la marca «por decidir» de una ficha cuando el usuario decide en ella o llega una decisión efectiva (sí o no) sobre ella
  - «sí» a X sobre una ficha con otro enlace: queda con X, origen usuario, aunque hubiera uno automático al mismo anime (criterio 22)
  - cambios que reagrupan: después `CatalogBuilder.regroup()`; favoritos, vistos y progreso son de la ficha y la siguen (criterio 13)
  - ficha que este equipo no tiene: la decisión queda guardada y se aplica cuando llegue (criterio 11)

DecisionGuard.filterAll(rows: List<AnimeFuente>) -> List<AnimeFuente>   // solo cambia las filas con origen automático (cambio del 15-dic: antes `filter(row): AnimeFuente?` con null = descartar)
  - el anime rechazado para esa ficha queda como fila automática «sin resultado», nivel «rechazado», sin anime (antes se descartaba)
  - APLICADO pasa a PENDIENTE si la ficha tiene algún «no» vigente o está «por decidir»: sale como duda y nunca se aplica solo
  - cualquier otra fila pasa sin cambio
  - los candidatos rechazados no salen en `pending()`

OldRejections.preview() -> Count                       // solo cuenta, no escribe
OldRejections.clean(backupConfirmed: Boolean) -> Count // sin copia confirmada lanza error y no hace nada
  - «no» antiguo = fila `SIN_RESULTADO`, origen usuario, anime nulo (la forma que ya no escribe ningún «no» nuevo)
  - transacción única; repetirla no duplica ni pierde; no toca «sí» ni enlaces automáticos
```

**Interruptor de aplicación** (`decisionsApply`, ajuste local, apagado por defecto; se enciende con `DecisionApply.enable(backupConfirmed: Boolean)`, que **lanza y no cambia nada si es `false`**, igual que `OldRejections.clean`; la orden por ADB lo exige): con él apagado, la sincronización sube lo propio y guarda lo recibido en `DecisionStore`, pero no cambia ningún enlace ni reagrupa. Lo enciende una orden por ADB, solo con la copia verificada confirmada y tras el recuento (criterio 18). **Disparo por ADB:** `SyncManager.setUrl` ya se cambia «por ADB» (documentado en su código); la tarea T7 lee cómo lo hace y usa el mismo canal, sin ninguna pantalla nueva ni ajuste visible.

## 4. Datos y flujo

**Tabla `DecisionRow` (UserDB, versión 9):** `fuente`, `slug`, `anilistId` (0 para la marca «por decidir»), `veredicto`, `fecha`, `fiable`. Clave primaria (`fuente`, `slug`, `anilistId`). Índice por (`fuente`, `slug`).

**Migración 8 → 9:**
1. Crear `DecisionRow`.
2. Rellenarla con los «sí» ya aplicados por el usuario (`FichaRow`: origen usuario, estado aplicado, con anime), `fiable = 0` y `fecha` la que tengan (criterio 16: cuentan como las más antiguas).
3. Los «no» antiguos **no** se copian: no guardan el anime y se eliminan aparte, con orden expresa.
4. Sentencias aparte (como `MIGRATION_7_8_SQL`) para probarlas con SQLite sin Android.

**Flujo al decidir:** `decide(sí)` → fila de enlace como hoy (por serie) y un `DecisionRecord` por cada ficha de la serie, con fecha de ahora y `fiable = 1`. `decide(no)` → **no** deja fila de usuario: fila automática «rechazado» por ficha, más el `DecisionRecord` con el anime rechazado. `undo` → vuelve la fila anterior como hoy y escribe `DESHECHO` sobre cada (ficha, anime) de esa decisión, con la fecha de ahora.

**Flujo al sincronizar** (`SyncManager.now`, tras `AnilistShare.run`, en su propio `runCatchingCoop`):
1. `DecisionShare.run` une lo local con el fichero compartido y sube lo que falte.
2. Con el interruptor encendido: `DecisionRules.effective` por ficha → `DecisionApply.plan` → `execute` → `regroup()` si algo cambia de grupo.
3. Con el interruptor apagado: solo se guarda.
4. Un fallo de lectura o escritura se registra y no invalida la sincronización de estados (spec §Behaviour); se reintenta en la siguiente.

**Limpieza (una vez por equipo, por orden expresa):** `preview()` → copia verificada del equipo (`tools/tv.js backup --confirm` y comprobación de que se lee) → orden del usuario → `clean(true)`. Se registra cuántas filas se eliminaron y la copia que las contiene.

## 5. Estrategia de pruebas

Dos mallas: puras (rápidas, deciden el comportamiento) y de convergencia (2 o 3 equipos simulados con `RemoteStore` en memoria, en el estilo de las pruebas de `AnilistShare` y `Removals`).

| Criterios | Nivel | Qué afirma | Qué se simula |
| --- | --- | --- | --- |
| 3, 4, 14, 16, 17, 27, 28 | Unitaria sobre `DecisionRules` | Gana la fecha; empates (`DESHECHO` > `NO` > `SI`); fecha futura cuenta como `now`; contrario sin fecha fiable devuelve duda; «deshecho» no caduca pasados 90 días; un «no» a Y no choca con un «sí» a X. | Reloj como parámetro |
| 1, 2, 5, 6, 10, 22 | Convergencia (2 equipos) | Un «no» o «sí» en A llega a B; deshacer llega; repetir no escribe nada; el «sí» sobre un automático al mismo anime consta como usuario. | `RemoteStore` en memoria, `AnimeFuenteDao` en memoria |
| 7, 8 | Convergencia | Descartes automáticos y dudas pendientes no se exportan. | Ídem |
| 9, 15 | Compatibilidad | Un equipo con el `AnilistShare` actual (la versión anterior real, sin cambios) sincroniza con una carpeta que ya tiene `kaizen-anilist-decisiones.json.gz`: ni falla, ni lo toca, ni pierde sus «sí»; y un equipo nuevo tras esa reescritura no ha perdido nada. | La clase real actual |
| 11, 25 | Convergencia | Decisión sobre una ficha ausente se guarda y se aplica cuando la ficha llega, también tras semanas simuladas. | Reloj y catálogo simulados |
| 13 | Integración sobre el agrupado | Tras un «no» recibido que separa una serie: mismo recuento de favoritos, vistos y progreso por ficha antes y después, sin duplicados. | Base en memoria con favoritos y vistos |
| 18 | Unitaria + integración | `preview` no escribe nada; con el interruptor apagado no cambia ningún enlace; interrumpir la aplicación a mitad y repetirla completa sin duplicar. | Fallo inyectado a mitad de transacción |
| 19, 21 | Unitaria sobre `DecisionGuard` y `pending()` | Tras rechazar X, Y sale como duda y no se aplica sola, X no se vuelve a preguntar; dos «no» se recuerdan; un tercer Z se pregunta. | Candidatos simulados |
| 20, 24 | Unitaria sobre `OldRejections` | Sin copia confirmada no hace nada; con ella elimina solo «no» antiguos; los «sí» y los automáticos quedan; la ficha queda «por decidir» y ningún escritor automático la aplica; un «no» antiguo recreado por una versión anterior no viaja y no se elimina solo. | DAO en memoria |
| 23 | Convergencia | A y B escriben a la vez el fichero compartido; tras una sincronización más ambos tienen las dos decisiones. | `RemoteStore` que simula la carrera |
| 26 | Migración | `check_migration.py` sobre una copia de una base real: mismas cifras en `FichaRow` y todos los «sí» presentes en `DecisionRow` con `fiable = 0`. | SQLite sin Android |
| 12 | Convergencia | Tras cualquier sincronización de 2 y 3 equipos con decisiones, deshaceres y caducidades de 90 días, ningún «sí» ni decisión desaparece salvo por una más reciente, un deshacer, la limpieza o un contrario sin fecha fiable. | Reloj y `RemoteStore` simulados |
| 19, 20 | Unitaria sobre `AnimeFuenteStore` con guardia | Cada tipo de escritura automática contra una ficha rechazada o «por decidir»: se descarta el rechazado, `APLICADO` pasa a `PENDIENTE`, y el candidato distinto sale en `pending()`; la marca se levanta al decidir. | DAO en memoria |
| Receptor de «deshecho» | Convergencia | B recibe el deshacer de A sin conocer lo que había antes: la ficha vuelve a ser duda del anime deshecho. | Ídem |

**Evidencia real (no es prueba unitaria):** en cada equipo, con orden del usuario, copia previa verificada, `preview()` y comparación de «Dudas de AniList» antes y después con `audit.py pending`; la salida y el recuento quedan en `docs/wiki/sdd/verifications/decisiones-dudas-entre-equipos-<fecha>.md`. La restauración de la copia se prueba antes en una copia desechable (criterio 20, «recuperable»).

## 6. Secuencia y dependencias

Cada tarea deja la compilación y las pruebas en verde.

1. **T1 `DecisionRules`** puro con sus pruebas (criterios 3, 4, 14, 16, 17, 27, 28).
2. **T2 Tabla y migración** `DecisionRow`, `DecisionStore`, esquema 9, prueba de migración (26). Depende de T1 para el tipo.
3. **T3 `DecisionShare`** y su fichero, con convergencia (1, 5, 6, 7, 8, 10, 23) y compatibilidad (9, 15). Depende de T1 y T2.
4. **T4 Escribir al decidir y deshacer** (`decide`, `undo`) y rellenado de los «sí». Sin cambio visible. Depende de T2.
5. **T5 `DecisionGuard`** en el punto único de escritura (`AnimeFuenteStore`) y en `pending()` (19, 20, 21), con una prueba por tipo de escritura automática y una búsqueda en el repositorio de cualquier acceso a la tabla de enlaces que se salte el punto. Depende de T1 y T2.
6. **T6 Conmutación:** llamada desde `SyncManager.now`, `DecisionApply` con interruptor apagado por defecto, plan y recuento (2, 11, 13, 18, 22, 25). Depende de T3, T4 y T5. **Primer commit que cambia el comportamiento** (sigue sin tocar ningún enlace mientras el interruptor esté apagado).
7. **T7 `OldRejections` y orden por ADB** del interruptor y de la limpieza (20, 24). Depende de T5 y T6.
8. **T8 Documentación y verificación** (`log.md`, `pendientes.md`, ayuda si procede, informe de verificación). Cierra el lote.
9. **Actos en equipos reales**, cada uno con su validación expresa, fuera de las tareas de código: instalar, copia verificada, `preview`, activar el interruptor y, aparte, limpiar los «no» antiguos. Primero la Shield; la tele y la tableta pasan por su propia sesión o con tu orden y su nota de reglas leída.

Paralelizable: T1 con el diseño de la migración (T2); T4 y T5 entre sí una vez hecha T2.

## 7. Riesgos y decisiones abiertas

Ordenados por daño posible.

1. **Aplicar decisiones reagrupa series y puede descolocar favoritos o vistos.** *Disparador:* un «no» que separa una serie o un «sí» que une. *Impacto:* alto (datos del usuario). *Mitigación:* interruptor apagado por defecto, recuento previo, copia verificada, prueba del criterio 13 con cifras por ficha, activación por orden expresa y primero en un equipo.
2. **Eliminar los «no» antiguos borra datos del usuario.** *Impacto:* alto. *Mitigación:* solo con `backupConfirmed`, transacción única, repetible, copia que los contiene (193 en la Shield, 30 en la tele, 10 en la tableta), prueba de restauración en copia desechable antes. Orden expresa aparte de la activación.
3. **Un escritor automático que se nos escape aplica un anime rechazado.** *Disparador:* una ruta nueva que escriba enlaces saltándose `AnimeFuenteStore`. *Mitigación:* la guardia está en ese único punto (no hay lista que mantener), una prueba por tipo de escritura automática y una búsqueda en T5 de cualquier otro acceso a la tabla de enlaces.
4. **La migración de Room falla en un equipo con datos reales** (la tele es Android 9, ARM32). *Mitigación:* sentencias de migración aparte y probadas con SQLite, copia verificada antes de instalar, instalación primero en la Shield.
5. **Relojes desfasados.** *Mitigación:* fecha efectiva = min(fecha, `vista`) (criterio 14); queda el límite que la spec acepta (reloj atrasado puede perder) y otro propio del diseño: dos equipos fijan `vista` distintas para una fecha futura y pueden resolver distinto hasta que una decisión posterior las iguala. Se descarta la regla de Lamport de las uniones portables (`decisions.md`, 28-nov) porque un sello Lamport propagaría fechas futuras, que el criterio 14 manda acotar; se registra la desviación en `decisions.md`.
6. **Dos equipos escriben el fichero compartido a la vez.** *Mitigación:* convergencia por reescritura en la siguiente sincronización (criterio 23); no hay bloqueo entre equipos y no se añade.
7. **El fichero de decisiones crece** (los «deshecho» no se purgan). *Impacto:* bajo (decenas o cientos de filas, comprimidas). *Mitigación:* se mide en la verificación; si molesta, otra especificación.
8. **El interruptor se enciende sin querer** o se olvida apagado. *Mitigación:* solo por ADB con confirmación, `preview` obligatorio antes, y se anota en el informe de verificación cuándo se encendió en cada equipo.
9. **Volver a un APK anterior sobre una base ya migrada a la versión 9 hace que Room falle** (no hay migración hacia atrás ni borrado destructivo). *Mitigación:* la vuelta atrás es restaurar la copia de la base del usuario anterior a la instalación; se dice en el informe de verificación y no se instala en otro equipo hasta probarlo en la Shield.
10. **Fichero compartido corrupto o de otra versión.** *Mitigación:* no se escribe ni se reescribe; se registra y el usuario decide (criterio 9).

**Decisiones abiertas (no bloquean empezar T1 a T5):**
- **Cómo se manda la orden por ADB** (interruptor y limpieza). Se decide en T7 leyendo cómo lo hacen hoy los ajustes por ADB.
- **Dónde se guarda la copia previa de la limpieza** (la de `tools/tv.js backup`, como para el resto de equipos): se confirma en T7.
- **La tableta y la tele tienen sesión propia:** cambiarlas desde esta sesión no está permitido; T9 pasa por su sesión o por tu orden expresa.

## Decisiones tomadas al planificar

- Registro de decisiones nuevo, por ficha y anime, en lugar de ampliar las filas de enlace.
- Fichero compartido nuevo, en lugar de una versión 2 del de enlaces.
- Un único punto de paso (`AnimeFuenteStore`) para la guardia de escrituras automáticas, en lugar de una lista de escritores; el «no» nuevo no deja fila de usuario.
- Orden (fiable, fecha efectiva) y `vista` local fijada una vez para acotar fechas futuras.
- «Deshecho» como veredicto del registro, sin caducidad, en lugar de las lápidas de `Removals`.
- Interruptor de aplicación apagado por defecto y encendido solo por orden expresa.

## Tasks
<!-- generated by tasks on 2026-12-15; IDs are stable, do not renumber. Riesgo = previsión manual por las rutas que toca (`rsc risk` no se ejecutó: sin instalar en local, `npx` descargaría el paquete); `implement` recalcula el nivel con el diff real. Comando de prueba de una clase: `./gradlew.bat --no-daemon :app:testDebugUnitTest --tests "<clase>"`. Todas las pruebas están en `app/src/test/java/app/kaizen/source/` salvo que se diga otra cosa. -->

| ID | [P] | Task | Done-check | Depends-on | Trace | Risk |
| --- | --- | --- | --- | --- | --- | --- |
| T001 |  | Escribir `DecisionRulesTest` (que falle): fecha más reciente, empates `DESHECHO` > `NO` > `SI`, orden (fiable, fecha efectiva), fecha futura = `vista`, dos «sí» a animes distintos, «no» a Y no choca con «sí» a X, «deshecho» no caduca a los 90 días, `undecided` | `--tests "app.kaizen.source.DecisionRulesTest"` falla porque `DecisionRules` no existe | — | AC3, AC4, AC14, AC16, AC17, AC27, AC28 | 1 |
| T002 |  | Implementar `DecisionRecord` y `DecisionRules.effective` (puro, sin I/O ni reloj propio) | T001 en verde; `:app:assembleTv` compila | T001 | AC3, AC4, AC14, AC16, AC17, AC27, AC28 | 1 |
| T003 |  | Escribir las pruebas de `DecisionStore` y de la migración 8→9 (que fallen): `put` no re-estampa ni rebaja `fiable`, `vista` se fija una vez, relleno de los «sí» con `fiable = 0`, los «no» antiguos no se copian, mismas cifras en `FichaRow` | `--tests "app.kaizen.source.DecisionStoreTest"` y `--tests "app.kaizen.database.MigrationTest"` fallan por falta de tabla | T002 | AC26 | 2 |
| T004 |  | Añadir `DecisionRow`, su DAO y `DecisionStore`, Room 9 con `MIGRATION_8_9` y sus sentencias aparte, esquema 9 exportado | T003 en verde; `python tools/audit/check_migration.py` sobre una copia de una base real: mismas cifras de favoritos y vistos y todos los «sí» presentes con `fiable = 0`; `:app:assembleTv` compila; el acceso a la base se hace desde `Dispatchers.IO` (constitución §2.2) | T003 | AC26 | 2 |
| T005 | [P] | Escribir `DecisionShareTest` (que falle): «no» y «sí» de A llegan a B, deshacer llega y respeta lo más reciente, repetir no escribe, descartes y dudas no viajan, escritura simultánea converge, error de lectura o fichero corrupto o versión desconocida no escribe, un `AnilistShare` actual (versión anterior) convive con el fichero nuevo, decisión de ficha ausente se conserva semanas, ningún «sí» desaparece, **reenviar una decisión conserva su fecha original (no se re-estampa)** y **un «deshecho» sigue deshecho tras simular más de 90 días con un equipo atrasado** | `--tests "app.kaizen.source.DecisionShareTest"` falla por falta de `DecisionShare` | T004 | AC1, AC5, AC6, AC7, AC8, AC9, AC10, AC11, AC12, AC15, AC23, AC24, AC25 | 1 |
| T006 |  | Implementar `DecisionShare` y el fichero `kaizen-anilist-decisiones.json.gz` (versión propia) | T005 en verde; `AnilistShareTest` existente sigue en verde | T005 | AC1, AC5–AC12, AC15, AC23–AC25 | 1 |
| T007 | [P] | Escribir las pruebas de `decide` y `undo` (que fallen): `decide(sí)` deja la fila de siempre y un registro por ficha con fecha de ahora y `fiable`; `decide(no)` deja fila automática «rechazado» y registro con el anime rechazado, sin fila de usuario; `undo` escribe `DESHECHO` | `--tests "app.kaizen.source.AnilistReviewDecisionTest"` falla | T004 | AC2, AC5, AC19, AC21 | 1 |
| T008 |  | Hacer que `AnilistReview.decide` y `undo` escriban el registro | T007 en verde; `AnilistReviewTest` existente en verde | T007 | AC2, AC5, AC19, AC21 | 1 |
| T009 | [P] | Escribir las pruebas de `DecisionGuard` en `AnimeFuenteStore` y `pending()` (que fallen): una escritura automática de cada tipo contra ficha rechazada («aplicado», «pendiente», `insertIfAbsent`, semilla, restauración), anime rechazado descartado, `APLICADO` pasa a `PENDIENTE` en ficha con «no» o «por decidir», otro anime sale como duda, el rechazado no vuelve a preguntarse, la marca se levanta al decidir | `--tests "app.kaizen.source.DecisionGuardTest"` falla | T004 | AC19, AC20, AC21 | 2 |
| T010 |  | Implementar `DecisionGuard` en `AnimeFuenteStore` y en `pending()`; buscar en el repositorio cualquier otro acceso a la tabla de enlaces que se salte el punto | T009 en verde; `grep` de `setLink`, `setLinkIfAbsent` y `animeFuenteDao()` sin accesos fuera de `AnimeFuenteStore` y de las escrituras de usuario; suite completa en verde | T008, T009 | AC19, AC20, AC21 | 2 |
| T011 |  | Escribir `DecisionApplyTest` (que falle): plan y recuento sin escribir, interruptor apagado no cambia ningún enlace, «no» recibido quita un aplicado y deja «rechazado», «sí» recibido sobre un automático al mismo anime consta como usuario y sobre otro anime manda el del usuario, «deshecho» deja la ficha como duda, ficha ausente se aplica al llegar, favoritos y vistos con el mismo recuento por ficha tras reagrupar, interrupción a mitad y repetición sin duplicar, fila cambiada desde el plan se salta, **par contrario sin fecha fiable (`undecided`) quita el enlace y deja la ficha como duda**, **`enable(false)` lanza y no enciende nada** | `--tests "app.kaizen.source.DecisionApplyTest"` falla | T006, T008, T010 | AC1, AC2, AC5, AC11, AC13, AC18, AC22, AC25 | 2 |
| T012 |  | Implementar `DecisionApply`, el ajuste local `decisionsApply` (apagado por defecto) y la llamada desde `SyncManager.now` tras `AnilistShare.run`, en su propio `runCatchingCoop`, con `regroup()` si cambia algo | T011 en verde; `SyncManagerTest` existente en verde; con el interruptor apagado una sincronización simulada no cambia ningún enlace; `enable(true)` es la única forma de encenderlo; el acceso a la base va por `Dispatchers.IO` | T011 | AC1, AC2, AC5, AC11, AC13, AC18, AC22, AC25 | 2 |
| T013 |  | Escribir `OldRejectionsTest` (que falle): `preview` solo cuenta, `clean(false)` no hace nada, `clean(true)` elimina solo filas de usuario «sin resultado» y sin anime, deja `sí` y automáticos, marca la ficha «por decidir», es repetible, ningún escritor automático aplica sobre ella, un «no» antiguo recreado después no viaja | `--tests "app.kaizen.source.OldRejectionsTest"` falla | T010, T012 | AC20, AC24 | 2 |
| T014 |  | Implementar `OldRejections` y las órdenes por ADB del interruptor y de la limpieza, por el mismo canal que ya usa `SyncManager.setUrl` (**primer paso: leer cómo funciona ese canal; si no existe uno reutilizable, parar y preguntar antes de seguir**); la orden del interruptor exige la confirmación de copia (`enable(true)`) | T013 en verde; el canal ADB elegido está citado en el código con su referencia; suite completa en verde | T013 | AC20, AC24 | 2 |
| T015 |  | Documentar: `docs/wiki/log.md`, `docs/wiki/pendientes.md`, `tools/README.md` si se añade herramienta, esqueleto de `verifications/decisiones-dudas-entre-equipos-<fecha>.md` | `node tools/ship.js docs` o `git diff` muestran las rutas; finales de línea sin cambiar | T014 | — | 0 |
| T016 |  | Cierre: todo en verde y revisión independiente del rango | `./gradlew.bat --no-daemon :app:testDebugUnitTest :app:assembleTv` exit 0; `node tools/ship.js check` sin IPs ni secretos; informe de `auditor-bee` sin bloqueantes | T001–T015 | AC1–AC28 | — |

**Actos en equipos reales (no son tareas de `implement`; cada uno exige validación expresa del usuario, copia verificada y una orden propia):**

| ID | Acto | Evidencia | Depende de |
| --- | --- | --- | --- |
| T017 | Instalar en la Shield (con `-f`) tras copia verificada de su base | `node tools/tv.js deploy`; `status` con favoritos y vistos iguales; sin FATAL | T016 |
| T018 | `preview` de decisiones recibidas y de «no» antiguos en la Shield | Recuentos escritos en el informe de verificación; nada cambiado | T017 |
| T019 | Encender el interruptor en la Shield | `audit.py pending` antes y después; favoritos y vistos iguales; captura de «Dudas de AniList» | T018 |
| T020 | Limpiar los «no» antiguos de la Shield (193) | Copia que los contiene, recuento antes y después, restauración probada antes en copia desechable | T019 |
| T021 | Repetir T017–T020 en la tele y en la tableta, por su propia sesión o con orden expresa, tras leer su nota de reglas | Informe por equipo (30 y 10 «no» antiguos) | T020 |

### Interfaces por tarea

**T005, T007, T009, T011 y T013 (tareas de prueba) — Consumes:** las firmas de las tareas de implementación que las siguen (T006, T008, T010, T012 y T014, más `DecisionRules` de T002 y `DecisionStore` de T004). Escriben contra esas firmas exactas y deben fallar solo porque el cuerpo aún no existe; una prueba y su implementación van al mismo trabajador.

**T002 — Interfaces**
- Produces: `DecisionRecord(fuente: String, slug: String, anilistId: Long, veredicto: Veredicto /* SI|NO|DESHECHO */, fecha: Long, fiable: Boolean, vista: Long)`; `DecisionRules.effective(records: List<DecisionRecord>): Effective`; `Effective(link: Long?, rejected: Set<Long>, undecided: List<Contested>)`. Orden: (fiable, min(fecha, vista)); a igualdad `DESHECHO` > `NO` > `SI`.

**T004 — Interfaces**
- Consumes: `DecisionRecord` (T002); `UserDB` versión 8 con `MIGRATION_7_8` y `MIGRATION_7_8_SQL` como modelo.
- Produces: tabla `DecisionRow(fuente, slug, anilistId, veredicto, fecha, fiable, vista)` con clave (`fuente`, `slug`, `anilistId`, `veredicto`) e índice (`fuente`, `slug`); `DecisionStore.put(records)`, `all()`, `forFicha(fuente, slug)`, `setNeedsDecision(fichas)`, `needsDecision(ficha)`; `UserDB.MIGRATION_8_9` y `MIGRATION_8_9_SQL`.

**T006 — Interfaces**
- Consumes: `DecisionStore`, `RemoteStore` (`list`, `read`, `write`).
- Produces: `DecisionShare.run(store: RemoteStore, local: DecisionStore, now: Long): Result`; fichero `kaizen-anilist-decisiones.json.gz` con versión propia; escribe solo si lo local trae una clave o fecha que falte; no escribe ante error de lectura, fichero corrupto o versión desconocida.

**T010 — Interfaces**
- Consumes: `DecisionStore.forFicha`, `needsDecision`.
- Produces: `DecisionGuard.filterAll(rows: List<AnimeFuente>): List<AnimeFuente>` aplicado dentro de `AnimeFuenteStore.put` e `insertIfAbsent` solo a filas con origen `AUTO`; el anime rechazado queda como «rechazado» sin anime; `APLICADO` → `PENDIENTE` en fichas con «no» o «por decidir».

**T012 — Interfaces**
- Consumes: `DecisionRules.effective`, `DecisionStore`, `AnimeFuenteDao`, `CatalogBuilder.regroup()`.
- Produces: `DecisionApply.plan(...)`: `Plan(cambios, seriesQueCambianDeGrupo)` sin escribir; `DecisionApply.execute(plan)` solo con `KaizenSettings.decisionsApply == true`, relee cada fila dentro de la transacción y salta la que cambió.

**T014 — Interfaces**
- Produces: `OldRejections.preview(): Int`; `OldRejections.clean(backupConfirmed: Boolean): Int` (lanza si es `false`); una orden por ADB para `decisionsApply` y otra para `clean`, por el canal de `SyncManager.setUrl`.

## Review Workload Forecast

| Dimension | Forecast | Why |
| --- | --- | --- |
| Estimated changed lines | 1 000–1 500 (unas 600 de código y 500 de pruebas) | 7 piezas nuevas (`DecisionRules`, `DecisionStore`, `DecisionShare`, `DecisionGuard`, `DecisionApply`, `OldRejections`, migración) y un fichero de pruebas por pieza |
| Files / areas | unos 20: `source/`, `database/` (esquema 9 y migración), `commons/sync/` (`SyncManager`), ajustes, pruebas, `docs/` | datos, sincronización y ajustes en el mismo lote |
| Risk | máximo 2; **8 tareas de nivel 2** (T003, T004, T009, T010, T011, T012, T013, T014) | tocan la base local, la escritura de enlaces y el borrado de datos del usuario |
| Suggested delivery | `ask-on-risk`: un commit por pareja prueba/implementación y revisión de `auditor-bee` en T004, T010, T012 y T014 | por encima del presupuesto de 400 líneas y con datos del usuario en juego |
