---
type: analysis
title: Análisis de consistencia — Puntuación única del parecido con AniList
tags: [sdd, analysis, anilist]
timestamp: 2026-12-01T13:40:00Z
slug: puntuacion-unica-anilist
---

# Análisis de consistencia (1-dic-2026)

Veredicto: **PASS con una corrección.**

- **Cobertura:** cada criterio de la spec (1 a 11) tiene tarea y comprobación en el plan (T1 a T7).
- **Contradicciones:** ninguna con la constitución §4.3, §4.5, §4.6. La spec no cambia nivel ni `VERSION` (criterio 10) y el plan tampoco.
- **Corregido:** la spec citaba la acción `ANILISH_AUTO` (errata) y la rejilla de decisiones no figuraba como tarea; ya está en T3/T5.
- **Deriva de alcance:** ninguna. No hay ajuste, botón ni pantalla nueva.
- **Ambigüedad restante (anotada, no bloquea):** pesos y umbrales son suposiciones declaradas; `rsc` no está instalado, así que la puerta `spec gate` no corrió y se comprobó a mano.
