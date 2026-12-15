---
type: analysis
title: Análisis de consistencia — Las decisiones sobre las dudas de AniList viajan entre equipos
description: Lectura cruzada de constitución, especificación, plan y tareas antes de implementar; cobertura de los 28 criterios, desvíos y contradicciones.
tags: [sdd, analysis, anilist, dudas, sincronizacion]
timestamp: 2026-12-15T15:00:00Z
topic: sdd
slug: decisiones-dudas-entre-equipos
---

# Análisis de consistencia — decisiones-dudas-entre-equipos

> Artefactos leídos: [constitución](../constitution.md) · [especificación](../specs/decisiones-dudas-entre-equipos.md) (28 criterios, aprobada 15-dic) · [plan y tareas](../plans/decisiones-dudas-entre-equipos.md) (T001 a T021). Solo se informa: no se ha editado ningún artefacto.

## Veredicto

**Primera lectura: GATE: BLOCKED** (0 críticos, 3 altos, 5 medios, 3 bajos). **Tras las correcciones (commit `b646a12`): GATE: PASS** (0 críticos, 0 altos; queda 1 medio aceptado, F4). Ver «Reanálisis» al final.

## Mapa de cobertura (criterio → plan → tareas)

| AC | Resumen | Plan | Tareas | Estado |
| --- | --- | --- | --- | --- |
| 1, 2 | Un «no» y un «sí» llegan a B; el «sí» consta como usuario | §3, §4 | T005, T007, T011, T012 | cubierto |
| 3, 4 | Más reciente gana; empate «no» | §0, §3 | T001, T002 | cubierto |
| 5, 6 | Deshacer llega y respeta lo más reciente | §3 | T005, T007, T011 | cubierto |
| 7, 8 | Descartes y dudas no viajan | §3 | T005 | cubierto |
| 9, 15 | Versión anterior no rompe nada | §0, §5 | T005 | cubierto |
| 10 | Repetir no cambia nada | §3 | T005 | cubierto |
| 11, 25 | Ficha ausente, sin caducidad | §3 | T005, T011 | cubierto |
| 12 | Nada desaparece salvo lo permitido | §5 | T005 | cubierto |
| 13 | Favoritos y vistos siguen a la ficha al reagrupar | §3, §5 | T011 | cubierto |
| 14 | Fecha futura, fijada una vez, sin re-estampar | §0, §3 | T001, T003 | **ambiguo** (F7) |
| 16 | Contrario sin fecha fiable vuelve a ser duda | §3 (`undecided`) | T001 | **GAP** (F2) |
| 17 | Dos «sí» a animes distintos | §3 | T001 | cubierto |
| 18 | Recuento previo, copia verificada, interrupción | §3, §4 | T011, T012, T014 | **GAP parcial** (F3) |
| 19, 21 | Otro anime sale como duda; varios «no» | §2, §3 | T007, T009, T010 | cubierto |
| 20 | Eliminar «no» antiguos con copia, ficha por decidir | §3, §4 | T013, T014, T020 | cubierto |
| 22 | «Sí» sobre automático al mismo anime consta como usuario | §3 | T011 | cubierto |
| 23, 24 | Escrituras simultáneas; «no» antiguo recreado | §5 | T005, T013 | cubierto |
| 26 | Migración sin perder datos | §4 | T003, T004 | cubierto |
| 27 | Deshacer un «no» deja el otro | §3 | T001 | cubierto |
| 28 | «Deshecho» no caduca | §0 | T001 | **ambiguo** (F8) |

Sin deriva: todo lo del plan y las tareas traza a un criterio, salvo lo señalado en F10 y F11.

## Hallazgos

| # | Severidad | Tipo | Artefacto A | Artefacto B | Conflicto | Resolver en |
| --- | --- | --- | --- | --- | --- | --- |
| F1 | **HIGH** | Constitución | Constitución §4.5 («una sola definición por cosa») y `decisions.md` 1-dic («no se crea un mecanismo nuevo») | Plan §0 y §2: «deshecho» del registro en lugar de las lápidas de `Removals` | Quedan **dos mecanismos** para «esto se quitó o deshizo»: `l/` de `Removals` (enlaces automáticos) y `DESHECHO` del registro. El plan lo justifica con evidencia (caducan a 90 días y se indexan por ficha, no por ficha y anime) y lo registra, pero la regla es del usuario y **no ha aceptado esa desviación**. | Usuario, luego `plan` |
| F2 | **HIGH** | Cobertura / código muerto | Spec AC16: el par contrario sin fecha fiable «vuelve a ser duda» | Plan §3: `Effective.undecided` se calcula, pero `DecisionApply` no dice qué hace con él; T011 no lo prueba | El criterio no tiene camino de aplicación ni prueba. Además, un campo que nadie consume incumple constitución §5.4 (sin código muerto). | `plan` y `tasks` |
| F3 | **HIGH** | Cobertura | Spec AC18: «no se aplica nada hasta que exista una copia verificada» | Plan §3 y T012: el interruptor es un ajuste que enciende una orden por ADB; solo `OldRejections.clean` recibe `backupConfirmed` | La condición de AC18 se cumple por procedimiento, no por código: nada impide encender el interruptor sin copia. | `plan` y `tasks` |
| F4 | MEDIUM | Ambigüedad | Plan §3 y T014 («mismo canal que `SyncManager.setUrl`») | Plan §7: «se decide en T7 leyendo cómo lo hace hoy» | Las órdenes por ADB del interruptor y de la limpieza dependen de un canal aún sin leer. Bloquea T014, no T001 a T013. | `plan` (antes de T014) |
| F5 | MEDIUM | Tareas | T008 (edita `AnilistReview.decide` y `undo`) | T010 (edita `AnilistReview.pending`), sin depender de T008 | Dos tareas pueden tocar el mismo fichero a la vez: colisión. | `tasks` (T010 depende de T008) |
| F6 | MEDIUM | Portadores | Tareas T005, T007, T009, T011 y T013 (pruebas) | Regla de `analyze`: un implementador aislado solo ve su tarea | Las tareas de implementación llevan bloque *Interfaces*; las de prueba no. Un trabajador aislado no conoce las firmas. | `tasks` |
| F7 | MEDIUM | Ambigüedad | Spec AC14: «al reenviarla se conserva su fecha original» | T005 (lista de casos) y T003 | Ninguna prueba nombra explícitamente que reenviar no re-estampa. | `tasks` |
| F8 | MEDIUM | Ambigüedad | Spec AC28: «deshecho» no reaparece pasados 90 días | T005 | T001 prueba la regla pura, pero ninguna prueba compartida simula más de 90 días con un equipo atrasado. | `tasks` |
| F9 | MEDIUM | Constitución | Constitución §2.2 (base de datos fuera del hilo principal) | T004, T012 | Ninguna done-check lo comprueba (`DecisionStore` ni la aplicación). | `tasks` |
| F10 | LOW | Trazabilidad | T015 y T017 a T021 | — | Sin criterio detrás; son documentación y actos en equipos, necesarios por constitución §5.6 y spec «Cómo lo demuestra». Se acepta. | — |
| F11 | LOW | Deriva menor | Plan §2: guardia también en `restoreMissing` y `saveSeedLinks` | Spec | Endurecimiento no pedido literalmente, cubierto por AC19 y AC20. Se acepta. | — |
| F12 | LOW | Método | Tareas: riesgo | `rsc risk` | Los niveles son previsión manual (no se ejecutó `rsc risk`); `implement` los recalcula. | — |

## Por qué importan los altos

- **F1.** Es una regla del usuario. Si se construye sin su aceptación, se hace trabajo sobre una excepción que puede querer revocar; si la rechaza, el criterio 28 (no caduca pasados 90 días) obliga a ampliar `Removals`, que es otro diseño.
- **F2.** Sin camino de aplicación, el criterio 16 quedaría sin cumplir aunque todas las pruebas pasen.
- **F3.** La seguridad de los datos del usuario no puede depender de que alguien recuerde hacer una copia antes de encender el interruptor.

## Enrutado recomendado

| Hallazgo | Fase | Cambio concreto |
| --- | --- | --- |
| F1 | Usuario → `plan` | Aceptar o rechazar la desviación; si se acepta, dejar la aceptación en `decisions.md` y citarla en el plan. |
| F2 | `plan` + `tasks` | Definir en `DecisionApply` qué pasa con `undecided` (la ficha vuelve a ser duda, quitando el enlace aplicado) y añadir su prueba a T011; o retirar `undecided` y declarar el criterio 16 cubierto por construcción. |
| F3 | `plan` + `tasks` | Que encender el interruptor exija `backupConfirmed`, como `clean`; añadirlo a T012/T014 y a una prueba. |
| F4 | `plan` | Cerrar el canal ADB antes de T014. |
| F5 a F9 | `tasks` | Dependencia T010 → T008; bloques *Consumes* en las pruebas; casos nombrados de AC14 y AC28; done-check de hilo en T004 y T012. |

Con tres altos, no se pasa a `implement`. Corregidos, se repite `analyze` (barato) antes de la primera línea de código.

## Reanálisis tras las correcciones

| # | Estado | Cómo quedó |
| --- | --- | --- |
| F1 | cerrado | El usuario aceptó la desviación el 15-dic («si»); registrada en `decisions.md` y citada en el plan §0. |
| F2 | cerrado | Plan §3: `undecided` quita el enlace aplicado y deja la ficha como duda; prueba añadida a T011. Ya no es código sin uso. |
| F3 | cerrado | `DecisionApply.enable(backupConfirmed)` lanza si es `false`; prueba en T011, done-check en T012 y T014. |
| F4 | **medio, aceptado** | T014 empieza leyendo el canal ADB y para y pregunta si no hay uno reutilizable. No bloquea T001 a T013. |
| F5 | cerrado | T010 depende ahora de T008 y T009. |
| F6 | cerrado | Las tareas de prueba declaran que escriben contra las firmas de su implementación y van con ella en el mismo trabajador. |
| F7, F8 | cerrado | Casos nombrados en T005 (reenvío sin re-estampar; «deshecho» tras más de 90 días con equipo atrasado). |
| F9 | cerrado | T004 y T012 exigen el acceso a la base por `Dispatchers.IO`. |
| F10, F11, F12 | aceptados | Sin cambio. |

**GATE: PASS.** Se puede pasar a `implement` empezando por T001. Lo único que queda por resolver antes de T014 es F4.

```json result-envelope
{
  "status": "complete",
  "executive_summary": "Gate bloqueado: 3 hallazgos altos (desviación de Removals sin aceptar, criterio 16 sin camino de aplicación, criterio 18 sin barrera de copia); el resto son ajustes de tareas.",
  "artifact": "docs/wiki/sdd/analysis/decisiones-dudas-entre-equipos.md",
  "next_recommended": "plan",
  "risk": "medium",
  "skill_resolution": { "used": ["analyze"], "missing": [], "fallback": [], "compact_rules": ["Report only.", "A finding without a location is an opinion."] },
  "evidence": ["informe escrito", "bloqueantes con artefacto y ubicación", "conflictos de constitución nombrados (F1, F9)"]
}
```
