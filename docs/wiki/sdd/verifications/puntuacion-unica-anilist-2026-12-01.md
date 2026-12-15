---
type: verification
title: Verificación — Puntuación única del parecido con AniList
tags: [sdd, verification, anilist, puntuacion]
timestamp: 2026-12-01T15:00:00Z
slug: puntuacion-unica-anilist
source_state: 25df87e (clean para los 16 ficheros del lote; árbol con ficheros ajenos sin versionar)
---

# Verificación (1-dic-2026)

Spec: [specs/puntuacion-unica-anilist.md](../specs/puntuacion-unica-anilist.md). Estado: **hecho en el árbol de trabajo, sin commit, sin publicar, sin instalar en ninguna tele.**

## Controles ejecutados

| Control | Resultado |
| --- | --- |
| `:app:testDebugUnitTest` completo | BUILD SUCCESSFUL, sin pruebas fallidas |
| `node tools/ship.js check` (pruebas + `:app:assembleTv` + datos sensibles) | limpio; SHA a auditar del lote real (con las tres pruebas nuevas, 16 ficheros) `3f52398fa905b57ef90ae5e28192e24089c15b6c0075ef51677a6bf8fd9f1365`; commit local `25df87e`, sin push |
| `python tools/backslash.py eol check` | sin cambios de finales de línea respecto a HEAD |
| `code_graph.py dead` | 0 candidatos |
| `code_graph.py unused` | nada en los ficheros de este cambio (14 imports sin uso de la entrega anterior, en `TextEditDialog.kt` y `VerifySourceDialog.kt`) |
| `rsc spec gate` | **no ejecutado**: `rsc` no está instalado; especificación comprobada a mano |
| Auditoría independiente `auditor-bee`, ronda 1 | APROBADO CON CAMBIOS; todos los hallazgos válidos corregidos (ver `progress/`) |
| Auditoría independiente, ronda 2 (solo lo cambiado) | APROBADO CON CAMBIOS: la rejilla se amplía a seis datos más y los textos pasan de «ninguna» a «el 0,8 %» (ver `progress/`) |

## Criterios de aceptación

| # | Criterio | Prueba |
| --- | --- | --- |
| 1 | 100 % solo con nada que reste | `SourceTests`: `el parecido empieza en 100 por cien y solo resta` |
| 2 | El 1,06 del emparejador se muestra ≤ 100 % (97 % sin bonos) | la misma, y `la pantalla dice el parecido…` (título 97 %) |
| 3 | Sin año ni episodios, máximo 90 % y lo dice | `sin año o sin episodios…` y `la pantalla dice…` |
| 4 | Sin un dato principal, máximo 95 % | `sin año o sin episodios…`; `noEpisodes` / `noYear` |
| 5 | Año y episodios distintos: 40 % con desglose | `cada dato que difiere resta su peso…` |
| 6 | Parecido resta la mitad | la misma (`formato (parecido)`: 87,5 %) |
| 7 | Siempre entre 0 y 100 % | `el parecido siempre esta entre 0 y 100 por cien` (4⁴ × 7 combinaciones) |
| 8 | ACCEPT con sus condiciones y parecido ≥ 65 % | `ParecidoRejillaTest` (con bonos de 0 a 0,09 y hasta seis datos más: se conserva el 99,2 % de las aceptaciones de antes; 71 de 9 328 pasan a preguntar, solo con bonos de +0,06 o más o con formato parecido; sin bonos y con el formato igual no se pierde ninguna) y `se resuelve solo lo clarisimo…` |
| 9 | REJECT con dos datos distintos y < 25 %; 85 % o más pregunta | `ParecidoRejillaTest`: `ninguna aceptacion…` (0,9 y 0,85 preguntan; 0,8 descarta) |
| 10 | `AnilistMatcher.score` y `VERSION` sin cambios | `AnilistSimilarityTest` (1,03, > 1,03, 0,75 con penalización, descarte < 0,1, `VERSION` 3) y el `git diff` de `AnilistMatcher.kt`: solo añade el parámetro `bonuses`, que por defecto deja cada rama igual |
| 11 | Compila y pasa | `ship.js check` |

## Lo que NO se ha comprobado

- **La pantalla en una tele con el mando.** No se ha instalado nada: la línea «Resta…» y «Máximo N %…» está probada como texto (`AnilistCompare.summary`), no vista. Comprobación pendiente del usuario.
- **Cuántas de las 631 dudosas reales cambian de decisión.** Los datos de las webs (año, episodios, estado) no van en las copias de la tele; la rejilla enumera todas las combinaciones sin frecuencias. Medirlo con `ANILIST_AUTO` sin `apply` (solo cuenta) tras instalar.
- **Descartes:** la escala nueva descarta más que la de antes (en la rejilla, 12 337 combinaciones pasan a descartarse y 155 de descartarse a preguntarse); descartar es «no se vuelve a preguntar».
- **Pesos y umbrales** (30/40/25/10/10/5 %, 65 %/25 %) son suposiciones declaradas en la spec; están en `AnilistCompare` y se cambian en un solo sitio.

## Vuelta atrás

Solo código, sin datos nuevos ni cambios de esquema: revertir el commit devuelve la escala anterior. Ningún enlace guardado cambia.
