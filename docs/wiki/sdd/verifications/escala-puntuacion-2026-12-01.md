---
title: Medición de la escala de puntuación del emparejado (1-dic-2026)
type: verification
tags:
  - kaizen
  - anilist
  - puntuacion
timestamp: 2026-12-01T12:00:00Z
---

# Medición: escala que empieza en 1 y solo resta

Solo lectura. Datos: `backups/tv-2026-12-01/anilist-links.json.gz` (28 538 enlaces) y `backups/fichas/fichas-anilist-20261201-112106.jsonl.gz` (7 322 fichas de AniList exportadas con `tv.js export-fichas`, que escribe un fichero en la Shield y nada más). Herramienta: `EscalaPuntuacionMedicionTest` (usa `AnilistMatcher` real; documentada en `tools/README.md`). Salida: `tmp_calidad/escala-20261201/escala-puntuacion.csv`.

## Validez de la medición

- 26 768 enlaces con ficha de AniList y puntuación; 118 sin ficha exportada.
- La reescritura de la puntuación con los bonos coincide con `AnilistMatcher.score` en 26 768 de 26 768.
- Reproduce la puntuación guardada en 22 321 de 22 334 «seguro» (99,94 %), 483 de 513 «dudoso» y 68 de 86 «probable». En «mal» (43 de 2 811), «manual», «mismo-id» y «web» no reproduce (esas puntuaciones se guardaron de otra forma): de esos niveles solo se usa la puntuación recalculada.

## Resultado

| Nivel | Total | Con bonos (hoy) | Sin bonos |
| --- | --- | --- | --- |
| seguro | 22 334 | 22 329 en 1,00 y 5 bajas | 22 139 en 1,00; 173 en 0,97-0,99; 8 en 0,95-0,96; 9 en 0,85-0,94; 5 bajas |
| probable | 86 | 24 en 0,97-0,99, 10 en 0,95-0,96, 36 en 0,85-0,94, 16 bajos | ninguno llega a 1,00; 20 en 0,95-0,96, 37 en 0,85-0,94, 29 bajos |
| dudoso | 513 | 10 en 1,00 (contradichos por otros datos) | 10 en 1,00 |
| mal | 2 811 | 1 993 en 1,00 | 1 807 en 1,00 |

- **Quitar los bonos baja 190 «seguro» (0,85 %) de 1,00 a 0,85-0,99.** Todos son de origen automático. Casos típicos: películas y especiales con un título casi igual («Given: Umi e», «Kyoukai no Kanata: I'LL BE HERE - Kako-hen», «Gintama Movie 3»), donde hoy el bono de año y formato empuja un 0,94 hasta 1,00.
- **No arregla los enlaces «mal»:** 1 807 de 2 811 tienen título perfecto aun sin bonos. La puntuación del título no los distingue; los delatan el año, los episodios o el formato, que hoy se miden en otra capa (`LinkEvidence`, `overall`).
- **Efecto indirecto a vigilar:** `levelWithEvidence` pasa un «probable» sin prueba a favor a «dudoso». Los 190 podrían perder su enlace aplicado hasta confirmarse, y como las uniones de series se apoyan en el id de AniList, algunas series podrían separarse.

## Valoración

Quitar solo los bonos aporta poco (190 fichas, sin tocar el grupo de errores real) y no resuelve el 106 %/100 % de la pantalla de dudas. La idea del usuario cobra sentido como **escala única**: empezar en 1 y restar título, temporada, año, formato, episodios, estado y estudio que no coinciden, para mostrar y para decidir, de modo que 100 % signifique «nada falla». Eso es un proyecto (nueva `AnilistMatcher.VERSION`, repetir el emparejado, medir antes los «mal» con los datos de episodios de las webs) que necesita validación expresa.
