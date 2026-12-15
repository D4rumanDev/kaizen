---
type: analysis
title: Análisis de consistencia — uniones-portables
description: Lectura cruzada de constitución, especificación, plan y tareas antes de implementar.
tags: [sdd, analyze, uniones]
timestamp: 2026-11-28T18:00:00Z
topic: sdd
slug: uniones-portables
---

# Análisis de consistencia — `uniones-portables`

Artefactos leídos: [constitución](../constitution.md) · [especificación](../specs/uniones-portables.md) (aprobada el 28-nov) · [plan](../plans/uniones-portables.md) (§0 a §7, `## Tasks` T001 a T025) · [decisiones](../decisions.md). Solo informe: no se ha corregido nada.

**Primera pasada: GATE: BLOCKED** (1 CRITICAL, 1 HIGH, 7 MEDIUM, 5 LOW). **Segunda pasada (28-nov, tras la resolución): GATE: PASS** — 0 CRITICAL, 0 HIGH, 0 MEDIUM, 1 LOW aceptado; ver «Segunda pasada» al final.

## 1. Mapa de cobertura (spec → plan → tareas)

Requisitos de la especificación: sus 14 criterios de aceptación (AC), las cláusulas de *Behaviour* y los objetivos.

| REQ | Requisito (resumen) | Sección del plan | Tareas | Estado |
|---|---|---|---|---|
| AC1 | Ficheros antiguos de la NAS en cualquier orden y 3 reinicios: 0 sospechosos y ninguna ficha cambia de serie | §5 fila 1, §3 sync | T014, T016, T017, T019, T024 | covered |
| AC2 | Regresión con copias reales: ninguna serie se une ni se parte (hoy 8) | §5 fila 2 | T016, T018 | covered |
| AC3 | Mismo resultado en orden A,B y B,A; importar dos veces = una | §3 contratos | T004, T005, T006, T007, T011 | covered |
| AC4 | Una separación sigue separada ante una unión de un fichero (anterior o posterior) | §2.1, §3 | T004–T007, T011, T012, T014 | covered |
| AC5 | Dos equipos con mismos enlaces y decisiones: mismas series | §2.1 | T002, T003, T006, T007 | covered |
| AC6 | Migración conserva favoritos, vistos, progreso y estados | §4 migración | T001, T008, T009, T010, T015, T023 | covered |
| AC7 | Unión manual sigue unida; separación sigue separada | §4 | T008, T009, T015, T023 | covered |
| AC8 | Informe con todas las uniones que desaparecen | §4 | T008, T009, T015 | covered |
| AC9 | Sin `FATAL`/`ANR`; reagrupado ≤ 68 s en la Shield | §0 | T007 (humo en el PC), T015, T023, T024 | covered (la medida real solo en T024) |
| AC10 | Los seis enlaces no se quitan dos veces | §2.1 tabla, §7 R9 | T013, T024 | covered |
| AC11 | `SPLIT` separa y se mantiene | §2.2 | T011, T012, T024 | covered |
| AC12 | Misma partición con distinto orden y retrasos | §5 fila 13 | T002–T007, T010, T024 | covered |
| AC13 | BRAVIA desde cero igual que la Shield | §5 fila 14 | T019, T025 | covered |
| AC14 | Camino de vuelta documentado y restauración probada antes de migrar | §Rollback | T020, T022 | covered, pero **choca con la constitución** (F1) |
| B1 | Un fichero ajeno o corrupto no puede unir ni borrar nada (*Behaviour*, errores) | — | — | **GAP** (F2) |
| B2 | Una regla con serie sin ficha viva se registra y no se aplica | §4 | T009 | covered (sin comprobación en el registro, F11) |
| B3 | Colisión de identidad entre fichas de una fuente: se avisa y no se unen | §3 `FichaId` | T002, T003 | covered |
| B4 | Equipo nuevo: sin heredar uniones de ningún fichero antiguo | §3 sync | T014, T025 | covered |
| G5 | Los datos del usuario no se pierden (incl. 31 portadas) | §0, §4 | T008–T010, T015, T023 | covered |
| — | Publicar `kaizen-sources` (`push --force`) y release | plan de equipos, etapas 7–8 | T025 | **DRIFT** (F6): no está en la especificación |
| — | Reagrupado de la BRAVIA «no peor que hoy (66–76 s)» | §0 | — | DRIFT leve (F12): no está en la especificación |

## 2. Hallazgos

| # | Sev. | Tipo | Artefacto A (lugar) | Artefacto B (lugar) | Conflicto | Resolver en |
|---|---|---|---|---|---|---|
| F1 | **CRITICAL** | Constitución | Constitución §5.2: «no restaurar nada sobre una app sana» | Spec AC14 y T022: restaurar una copia desechable en la Shield, que tiene la app sana | Tal como está escrita, la regla prohíbe la prueba que la especificación exige antes de migrar | `clarify` (el usuario decide) o `constitution` |
| F2 | **HIGH** | GAP | Spec §Behaviour «Error paths»: un fichero ajeno o corrupto no puede unir ni borrar nada | Plan §3 y tareas T004, T005, T014 | Ninguna tarea ni criterio fija topes y validación del fichero ajeno (máximo de decisiones, tamaño de campos, ids hexadecimales válidos, solo fuentes conocidas) que hoy hacen `MAX_IMPORT_KEYS`, `MAX_IMPORT_MEMBERS`, `MAX_IMPORT_SLUG` y la lista de fuentes en `UserTitles.import`; al retirarse ese código (T018) se perdería la defensa | `plan` / `tasks` |
| F3 | MEDIUM | Contradicción (referencias) | Plan §0 (línea 20), §2 diagrama, §6 diagrama y R3/R9/R10 citan «T9», «T10», «T11», «T1–T8», «T5»… | `## Tasks`: la conmutación es T017, la retirada T018, `Migration.plan` es T009 | Dos numeraciones en el mismo documento. §0 lo hereda cada tarea aislada: «no cambia el comportamiento hasta T9» se leería como `Migration.plan`, que es una función pura | `plan` (editorial) |
| F4 | MEDIUM | AMBIGUOUS | T016 | `audit.py groups` (`tools/audit/wrong_groups.py`) | El criterio de T016 usa `audit.py groups` «sobre el resultado simulado», pero la herramienta lee una carpeta de copia con `kaizen-backup-*.json` y `anilist-links.json.gz`; no hay copia en una simulación. No queda claro cómo se mide | `tasks` |
| F5 | MEDIUM | AMBIGUOUS | T017, done-check «ninguna referencia nueva al código viejo» | — | No es binario ni comprobable por una persona o una máquina sin más | `tasks` |
| F6 | MEDIUM | DRIFT | T025 (`push --force` de `kaizen-sources`, release, reinstalar la BRAVIA) | Spec §Goals / §Non-goals / AC | La especificación solo cubre la BRAVIA desde cero (AC13). Regenerar y publicar las semillas y forzar el repositorio no figuran en objetivos, fuera de alcance ni criterios; solo como suposición. Es petición del usuario, pero queda sin contrato | `specify` / `clarify` (decidir si es un criterio o una operación fuera de la spec) |
| F7 | MEDIUM | Portador incompleto | T012, T013, T015 | `tasks`, «Interfaces por tarea» | T014 consume `Removals.linkKey` de T013 y T017 consume `splitGroups` de T012 y la migración de T015, pero esas tareas no declaran su `Produces` con firma exacta | `tasks` |
| F8 | MEDIUM | GAP de cableado | T017 y T018 (lista de ficheros a cambiar) | Código: `MergeProposals.find(rules: TitleRules…)`, `Catalog.siblingFichas(UserTitles.rules…)`, `AnimeSource` (`UserTitles.coverOf`/`coverOfKey`), `SeriesDedupe`/`seriesKeyOf`, recuento de reglas huérfanas en `SeriesIds.load` | T017 nombra seis pantallas y T018 solo `SeriesDedupe`; los otros usuarios de `TitleRules`/`UserTitles` quedan sin tarea. La comprobación `grep TitleRules` de T018 los encontraría tarde | `tasks` |
| F9 | MEDIUM | Operación de riesgo sin plan por pasos | T022, T023, T024, T025 | Reglas del usuario §Definiciones («plan validado: cada paso nombra componente, versión de destino, equipo y efecto, copia previa y forma de revertir») | Cada tarea de equipo es una línea; hace falta el plan numerado con sus campos en el momento de pedir la validación, sobre todo T022 (restaurar), T023 (migrar) y T025 (`push --force`, desinstalar) | `tasks` (se redacta al pedir la validación) |
| F10 | MEDIUM | Contradicción (antecedente) | [Propuesta §4.1](../../propuesta-uniones-portables.md): «64 bits, `Long` con signo» | Plan §0 y decisiones: 63 bits, siempre `> 0` | Hay dos definiciones del id de ficha | `plan` (editar la propuesta) |
| F11 | LOW | AMBIGUOUS | T015, done-check | Spec §Behaviour: la regla huérfana se registra y no se aplica | La prueba de T015 no comprueba la línea de registro con el resumen | `tasks` |
| F12 | LOW | DRIFT | Plan §0: «BRAVIA no peor que hoy (66–76 s)» | Spec AC9: solo la Shield, 68 s | Un requisito que la spec no tiene | `plan` (quitarlo o llevarlo a la spec) |
| F13 | LOW | Constitución (desfase) | Constitución §5.3 lista las auditorías sin `groups` | `tools/README.md` y plan T019 la usan | La constitución está desactualizada; el fichero lo reformatea markdownlint y `ship.js` lo excluye | `constitution` (decisión del usuario) |
| F14 | LOW | Constitución (alcance) | Constitución §5.1: «push sin `--force`» (de `ship.js`, repositorio de la app) | T025: `push --force` de `kaizen-sources` | No hay choque directo (otro repositorio, petición del usuario, con copia previa y `--force-with-lease`), pero no está dicho; conviene dejarlo en `decisions.md` | `plan` (anotar) |
| F15 | LOW | Cobertura débil | Spec «What it must respect»: D-pad intacto | Tareas | Ninguna tarea ni criterio comprueba que el foco y la navegación no cambian en las pantallas tocadas por T017 | `tasks` (añadir una comprobación manual a T024) |

## 3. Comprobaciones que sí pasan

- **Constitución §3.1/§3.2** (compilación `assembleTv`, pruebas verdes antes de cerrar): cada tarea de código termina en `ship.js check`.
- **Constitución §4.2** (la unión es contra AniList, por id): el plan no añade ninguna vía automática de unión; la partición reutiliza `SeriesMatch`, `JoinRules` y `LinkEvidence`.
- **Constitución §4.5 y decisión «unificar sin duplicar»:** una sola definición de la partición y de las reglas; el plan retira `TitleRules`, la regla 3 y `joinGroupsNow` en T018.
- **Constitución §5.2:** el aviso antes de instalar queda en T023 y en la orden vigente («no instales nada hasta que te avise»).
- **Constitución §5.4/§5.5/§5.6:** código muerto (T018), finales de línea (plan §0) y documentación y réplica (T020).
- **Dependencias:** sin ciclos; T002/T004 son disjuntas (`[P]` correcto); T013 no comparte ficheros con T002–T012; T018 y T019 tocan áreas distintas. T001 no declara `[P]` aunque es independiente: inofensivo.
- **Contratos y pruebas:** cada contrato de §3 tiene al menos una prueba en §5; cada AC tiene una tarea.
- **§0 Restricciones globales presente** y con valores literales (id, versión de formato, umbral, cifras de datos).

## 4. Enrutado recomendado

| Fase | Qué se arregla | Hallazgos |
|---|---|---|
| **Usuario / `clarify`** | Decidir cómo se prueba la restauración sin chocar con §5.2 (opciones: confirmar que la regla trata del diagnóstico de «datos borrados» y no de una prueba deliberada; hacer la prueba solo en el PC con una base de pruebas; o modificar la regla) y si publicar `kaizen-sources` pasa a ser criterio de la spec | F1, F6 |
| **`plan`** | Unificar la numeración de tareas en la prosa; añadir al plan la validación y los topes de ficheros ajenos (§3 contrato de sincronización); corregir la propuesta y quitar o justificar el requisito de la BRAVIA; anotar el `--force` en `decisions.md` | F2, F3, F10, F12, F14 |
| **`tasks`** | Concretar T016 y T017; añadir `Produces` a T012, T013 y T015; ampliar T017/T018 con los demás usuarios de `TitleRules`; añadir en T004/T014 la prueba del fichero corrupto y hostil; comprobar el D-pad en T024; plan por pasos de T022–T025 al pedir la validación | F2, F4, F5, F7, F8, F9, F11, F15 |
| **`constitution`** | (decisión del usuario) añadir `groups` a §5.3 | F13 |

## 5. Qué pasa si se deja

- **F1:** si se ignora, T022 incumple una regla escrita; si se obedece al pie de la letra, AC14 no puede cumplirse y la migración se haría sin la restauración probada que el usuario pidió.
- **F2:** sin tarea, el código nuevo aceptaría reglas de cualquier fichero sin topes, que es más débil que el actual.
- **F3 a F10:** no impiden empezar, pero cada uno acaba como un hueco que se descubre dentro de una tarea (una referencia que sobra, una firma que no coincide, una prueba que no se puede ejecutar).
- **Resto (LOW):** aceptables con constancia.

La puerta se abre cuando F1 y F2 estén resueltos (los MEDIUM se resuelven o se aceptan expresamente).

## 6. Segunda pasada (28-nov, tras resolver)

El usuario resolvió las dos decisiones y `plan` y `tasks` corrigieron lo suyo. Cada hallazgo, releído contra el artefacto actual:

| # | Estado | Cómo quedó |
|---|---|---|
| F1 | Resuelto | El usuario aclaró §5.2: trata del diagnóstico de «datos borrados», no de una prueba deliberada con copia previa y validación propia. Anotado en [decisions.md](../decisions.md); T022 lo cita. La constitución no se edita. |
| F2 | Resuelto | §3 «Contrato de ficheros ajenos» (topes, validación, rechazo entero sin efecto, marcas futuras descartadas), riesgo R11 y pruebas corruptas/hostiles en T004, T005 y T014. |
| F3 | Resuelto | Numeración unificada (T001 a T025) en §0, diagramas, §6, R3, R5, R9, R10 y cierre; sin «T9/T10/T11» sueltos. |
| F4 | Resuelto | T016 escribe el estado simulado como carpeta de copia y se mide con `audit.py groups` sobre ella. |
| F5 | Resuelto | T017 con un `grep` concreto como criterio. |
| F6 | Resuelto | Decisión del usuario: operación fuera de la spec, con su validación y copia previa; anotado en `decisions.md`. |
| F7 | Resuelto | Bloques *Interfaces* de T012, T013 y T015. |
| F8 | Resuelto | T017 y T018 nombran `MergeProposals`, `Catalog.siblingFichas`, portadas de `AnimeSource`, `SeriesDedupe`/`seriesKeyOf` y el recuento de `SeriesIds.load`. |
| F9 | Resuelto | Nota en la introducción de las tareas: cada validación de T022 a T025 lleva antes su plan por pasos. |
| F10 | Resuelto | Propuesta §4.1 con 63 bits y bit de signo a 0. |
| F11 | Resuelto | T015 comprueba la línea de registro con el resumen de reglas huérfanas. |
| F12 | Resuelto | Plan §0: la BRAVIA se mide y anota, sin umbral de contrato. |
| F13 | Aceptado (LOW) | La constitución §5.3 no lista `groups`; el fichero lo gestiona el usuario. Sin efecto en la implementación. |
| F14 | Resuelto | Anotado en `decisions.md`. |
| F15 | Resuelto | T024 incluye la comprobación manual con el mando. |

**GATE: PASS.** Cobertura: los 14 criterios y las cláusulas de comportamiento tienen tarea; ninguna tarea sin criterio salvo las de inventario, herramientas y documentación, que sirven a AC6, AC13 y AC14.
