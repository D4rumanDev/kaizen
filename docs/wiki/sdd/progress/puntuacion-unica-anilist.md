---
type: progress
title: Progreso — Puntuación única del parecido con AniList
tags: [sdd, progress, anilist]
slug: puntuacion-unica-anilist
---

# Progreso: puntuación única

Plan: [plans/puntuacion-unica-anilist.md](../plans/puntuacion-unica-anilist.md). Regla vigente: **no se instala nada ni se publica** sin validación expresa del usuario.

## Decision queue

- [review-after] Q1 — El usuario confirma la referencia de salida de la spec (textos y porcentajes de *Acceptance criteria*) y los pesos de las restas, escritos por el agente en autopilot, spec `puntuacion-unica-anilist`, T2
- [review-after] Q2 — Ver la pantalla de dudas en la tele con el mando (línea de restas y límite); no se ha instalado, T4
- [review-after] Q4 — Los umbrales de la resolución automática pasan a 65 %/25 % (rejilla en `ParecidoRejillaTest`); la escala nueva descarta más que la de antes (12 337 casos de la rejilla pasan a descartar) y descartar es «no se vuelve a preguntar»: comprobar con las dudosas reales antes de dar la aplicación automática por buena (`ANILIST_AUTO` sin `apply` solo cuenta), spec `puntuacion-unica-anilist`, T3
- [review-after] Q3 — Medir cuántas de las 631 dudosas cambian de decisión con datos reales de las webs (necesita exportarlos de la tele), T5

## Registro

- 1-dic: spec, plan y análisis escritos. `rsc` no está instalado: `spec gate` sin ejecutar, comprobado a mano.
- T1 (`AnilistMatcher.similarity`, `AnilistSimilarityTest` 4/4), T2 (`AnilistCompare.parecido`, `Fact`, `Deduction`, `summary`), T3 (`auto` con el parecido; `judge` con el título sin bonos) y T4 (pantalla: `AnilistCompare.summary`) hechas el 1-dic; T5: pruebas viejas adaptadas y `ParecidoRejillaTest` (3 pruebas). `ship.js check` limpio (SHA `5c21c16a…6764` (último), 1 458+ pruebas, `assembleTv`); `code_graph.py dead` 0 y `unused` sin nada de estos ficheros (14 imports sin uso de la entrega anterior, en `TextEditDialog.kt` y `VerifySourceDialog.kt`).
- **Auditoría independiente (`auditor-bee`, 1-dic): APROBADO CON CAMBIOS.** Hallazgos y resolución: (1) posible error de compilación en `similarity ?: title`: descartado con evidencia (`ship.js check` compila y pasa); (2) la rejilla usaba el mismo número como título y como similitud, y en la app el título lleva bonos: confirmado midiendo (parecido mínimo de las aceptaciones de antes 0,75 / 0,72 / 0,69 / 0,66 con bonos 0 / 0,03 / 0,06 / 0,09) y corregido con `ACCEPT_FROM` = 0,65 y una prueba con bonos. **Ronda 2** (APROBADO CON CAMBIOS): la rejilla solo variaba tres datos «otros» y `compare` puede tener seis; ampliada, se pierde el 0,8 % de las aceptaciones de antes (71 de 9 328, a preguntar: dirección segura), solo con bonos de +0,06 o más en el título o con formato parecido; el comentario y la spec dicen ahora eso y no «ninguna»; (3) `score` sin cambios: el `git diff` de `AnilistMatcher.kt` solo añade el parámetro `bonuses` (con `true`, cada rama es idéntica) y se añadió una prueba de penalización; (4) duplicación del fallback de `auto`: documentado como aproximación solo para pruebas; (5) «falta año / faltan episodios»; (6) redondeo hacia abajo del parecido y hacia arriba de las restas; (7) tolerancia en el descarte y prueba del límite 85 %.

