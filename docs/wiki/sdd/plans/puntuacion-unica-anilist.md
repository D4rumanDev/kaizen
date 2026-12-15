---
type: plan
title: Plan — Puntuación única del parecido con AniList
description: Cómo se construye la escala que empieza en 100 % y solo resta, en un solo sitio (AnilistCompare), sin tocar el nivel del emparejado.
tags: [sdd, plan, anilist, puntuacion]
timestamp: 2026-12-01T13:30:00Z
topic: sdd
slug: puntuacion-unica-anilist
status: approved-in-autopilot
---

# Plan — Puntuación única del parecido con AniList

Spec: [specs/puntuacion-unica-anilist.md](../specs/puntuacion-unica-anilist.md). Aprobado en autopilot (1-dic-2026). **Nada se instala ni se publica**: el cambio se queda en el árbol de trabajo con pruebas y auditoría; instalar y publicar piden validación expresa aparte.

## Decisiones técnicas

- **Una sola definición.** `AnilistMatcher` gana `similarity(title, candidate)`: el mismo `scored(...)` con un parámetro que quita los bonos (no hay segunda copia de las penalizaciones). `score` sigue igual (nivel, enlaces guardados, descarte, `VERSION` 3).
- **`AnilistCompare.overall(title, others)` desaparece** y lo sustituye `parecido(title, facts)`: `Fact(clave, match, peso, principal)`. Es el único sitio con los pesos (constitución §4.5). `compare` construye los `Fact` con los pesos de la spec y devuelve en `Compared` el parecido (`overall`), el título sin bonos (`similarity`), las restas (`deductions`) y el límite (`limit`, `limitedBy`).
- **`auto`** conserva su firma y sus condiciones; recibe el parecido ya calculado (parámetro con valor por defecto para las llamadas de prueba) y compara con 0,9 y 0,4.
- **Pantalla:** `AnilistReviewTabs` pinta el parecido, el título sin bonos y, bajo la línea, el desglose y el límite si los hay. Sin pantalla nueva.
- **`AnilistAutoReview.judge`** calcula el título sin bonos y lo pasa a `compare`; el `titleScore` actual se mantiene para el descarte y para la puntuación que se guarda al aceptar.

## Tareas

| # | Tarea | Riesgo (pronóstico) | Criterios | Comprobación |
| --- | --- | --- | --- | --- |
| T1 | `AnilistMatcher.similarity` (parámetro de bonos en `scored`) + prueba de que `score` no cambia | tier 1 | 2, 10 | `AnilistMatcherTest`/`AnilistScoresTest`: casos 1,03/1,06/1,09 iguales y `similarity` ≤ 1 |
| T2 | `AnilistCompare.parecido`, `Fact`, `Deduction`, límite; `compare` y `Compared` nuevos; `overall` viejo fuera | tier 1 | 1 a 7 | Pruebas con salida exacta por criterio |
| T3 | `auto` con el parecido nuevo (umbrales 0,9 y 0,4), `judge` con el título sin bonos | tier 1 | 8, 9 | Pruebas de ACCEPT/REJECT/ASK y rejilla de decisiones hoy frente a nueva |
| T4 | Pantalla: línea de restas y límite | tier 1 | 3, 5 | Compila; texto probado con una función pura (`ParecidoText`) |
| T5 | Pruebas viejas adaptadas (`overall` y `compare`) y rejilla sintética | tier 1 | 8, 9 | `:app:testDebugUnitTest` |
| T6 | Documentación: `emparejado-anilist.md`, `architecture.md`, `CODEBASE-MAP.md`, log, pendientes, `tools/README.md` | tier 0 | — | Revisión + `eol check` |
| T7 | Cierre: `ship.js check`, auditoría independiente (`auditor-bee`), verificación | tier 1 | 11 | Informe de verificación |

Orden: T1 → T2 → T3 → T4 → T5 → T6 → T7. Sin tareas paralelas (tocan los mismos ficheros).

## Riesgos

1. **Pesos mal calibrados** cambian ACCEPT/REJECT: la rejilla de T5 lo cuenta y se anota; las constantes están en un solo sitio.
2. **Doble resta leve** (nombre con temporada/año/formato frente a datos de las webs): aceptada en la spec.
3. **Datos reales de las dudosas** (episodios, año de las webs) no están en las copias: no se puede medir en producción; queda como comprobación para el usuario y como `review-after`.
4. **Vuelta atrás:** el cambio es solo de código y sin datos nuevos: revertir el commit basta; ningún enlace cambia.
