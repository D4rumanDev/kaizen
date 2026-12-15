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

Estado: **Shield hecha; tele y tablet pendientes** (por su propia sesión). El usuario ordenó el 15-dic el push, instalar y activar+limpiar en la Shield. Spec: [decisiones-dudas-entre-equipos](../specs/decisiones-dudas-entre-equipos.md).

| Criterio | Medida | Resultado |
| --- | --- | --- |
| Pruebas unitarias y compilación (`:app:testDebugUnitTest :app:assembleTv`) | verde tras T014 (commit `dac7ce5`) | cumplido |
| Migración 8→9 sobre SQLite (`tools/audit/check_migration.py`) | «TODO CORRECTO» | cumplido (sin base real de la Shield) |
| Arranque en la Shield tras migrar | instalada el 15-dic: sin `FATAL` ni ANR, 310 favoritos, 6961 vistos, 7360 fichas | cumplido |
| Decisiones guardadas en la Shield tras migrar | `tv.js decisions`: 495 decisiones guardadas (la app de TV no es depurable; no se vio la tabla por dentro) | cumplido |
| Mismo recuento de «Dudas de AniList» antes y después (`audit.py pending`) | antes 372 fichas por revisar y 253 candidatos (`tv-2026-12-15-1359`); después 372 y 253 (`tv-2026-12-15-1400`) | cumplido |
| «No» y «deshacer» a mano con el mando | sin hacer (lo hace el usuario) | pendiente |
| Aplicación entre equipos (`enable`) y limpieza (`clean`) | con orden expresa del usuario, copia `tv-2026-12-15-1359` (51 ficheros, 193 «no» antiguos = `noAntiguos` 193, filas completas, versión 1): `enable` → aplicar=true; `clean` → 193 eliminados, `noAntiguos=0`; la copia posterior no tiene ninguno; 310 favoritos, 6961 vistos, 7360 fichas iguales; sin FATAL ni ANR | cumplido |
| Tele y tablet | por su propia sesión | pendiente |

Copias: `backups/tv-2026-12-15-1204` (previa a la migración, 50 ficheros, JSON legible; no se probó a restaurarla).

Antes de `clean`: comparar `noAntiguos` de `DECISIONS status` con las filas de usuario «sin_resultado» sin anime del `anilist-links.json.gz` de una copia nueva bajada al PC, y probar la restauración en una copia desechable.
