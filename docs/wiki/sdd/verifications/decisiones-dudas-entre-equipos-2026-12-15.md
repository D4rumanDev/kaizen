---
title: Verificación - decisiones de las dudas de AniList entre equipos (15-dic-2026)
type: verification
tags:
  - kaizen
  - sdd
  - anilist
timestamp: 2026-12-15T14:00:00Z
---

# Verificación de las decisiones entre equipos (15-dic-2026)

Estado: **parcial**. Hecho en código y en unidad; los actos en equipos reales esperan la orden expresa del usuario. Spec: [decisiones-dudas-entre-equipos](../specs/decisiones-dudas-entre-equipos.md).

| Criterio | Medida | Resultado |
| --- | --- | --- |
| Pruebas unitarias y compilación (`:app:testDebugUnitTest :app:assembleTv`) | verde tras T014 (commit `dac7ce5`) | cumplido |
| Migración 8→9 sobre SQLite (`tools/audit/check_migration.py`) | «TODO CORRECTO» | cumplido (sin base real de la Shield) |
| Arranque en la Shield tras migrar | instalada el 15-dic: sin `FATAL` ni ANR, 310 favoritos, 6961 vistos, 7360 fichas | cumplido |
| Tabla `DecisionRow` y recuento de «sí» migrados en la Shield | la app de TV no es depurable | **pendiente** (se verá con `DECISIONS status` tras T014 instalada) |
| Mismo recuento de «Dudas de AniList» antes y después (`audit.py pending`) | sin medir | pendiente |
| «No» y «deshacer» a mano con el mando | sin hacer | pendiente |
| Aplicación entre equipos (`enable`) y limpieza (`clean`) | **no ejecutadas**: exigen orden expresa y copia verificada | pendiente |
| Tele y tablet | por su propia sesión | pendiente |

Copias: `backups/tv-2026-12-15-1204` (previa a la migración, 50 ficheros, JSON legible; no se probó a restaurarla).

Antes de `clean`: comparar `noAntiguos` de `DECISIONS status` con las filas de usuario «sin_resultado» sin anime del `anilist-links.json.gz` de una copia nueva bajada al PC, y probar la restauración en una copia desechable.
