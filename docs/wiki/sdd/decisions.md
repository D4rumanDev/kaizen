---
title: Decisiones SDD
type: note
tags:
  - kaizen
  - sdd
updated: 2026-11-28
---

# Decisiones SDD (solo se añade)

## 2026-11-28 · uniones-portables

- **Alcance del cambio:** se corrige de raíz (identidad de la ficha igual en todos los equipos, reglas con tiempo, agrupado sin memoria), no solo la importación. *Quién:* el usuario. *Por qué:* «la mitigación solo mitiga; el problema son los ids locales». Spec: [uniones-portables](specs/uniones-portables.md).
- **Uniones antiguas sin respaldo:** se acepta su pérdida; queda un informe de trazabilidad. *Quién:* el usuario (`clarify`).
- **Conflicto unir/separar entre decisiones del usuario:** manda la más reciente; empate, separar; separar gana siempre a lo automático. *Quién:* el usuario.
- **Restauración de copias:** se prueba antes de migrar la Shield, con copia desechable y validación propia. *Quién:* el usuario.
- **Prueba de la BRAVIA desde cero:** dos variantes, primero sin repositorio y después con `kaizen-sources`. *Quién:* el usuario.
- **Id de ficha:** hash de fuente y slug (SHA-256 truncado a 64 bits). *Quién:* el usuario propuso el hash; el tamaño y la función los fija el plan.
- **Aislamiento de la Shield durante la prueba:** `sync_auto`, `repo_descargas`, `smb_auto` y `smb_descubrir` en `false`. *Quién:* el usuario.
- **kaizen-sources:** ya es público; no se cambia nada.

## 2026-11-28 · uniones-portables · plan

- **Id de ficha de 63 bits positivo** (SHA-256 de `fuente`+`0x00`+`slug`, 8 primeros bytes, bit de signo a 0). *Por qué:* `KaizenProgress.Key.isValid` exige `seriesId > 0`, `0` significa «sin serie» y los ids son parte de la clave primaria de `Record`/`FavoriteAV1`. Sustituye al «64 bits» de la propuesta.
- **Id de serie = menor id de ficha del grupo.** Mismo criterio que hoy usa `SeriesIds.assign` (gana el menor), pero derivado y no repartido por un contador.
- **Sin cambio de esquema de Room:** la tabla `Ficha` ya lleva `seriesId`; el id sigue siendo un `Long` local, derivado.
- **Marca de tiempo de Lamport** (`max(reloj, mayor visto + 1)`) y desempate separar > unir > quitar: la BRAVIA ya tuvo el reloj mal en agosto.
- **Lápidas de enlaces de AniList con `Removals`** (`l/fuente:slug`): no se crea un mecanismo nuevo. Causa probable de las seis series que se quitan y vuelven: `AnilistShare.linksToTake` acepta el enlace remoto cuando aquí no hay fila.
- **Todo cambio aditivo hasta T9**; solo T9 cambia el comportamiento. Aislamiento por worktree descartado: ya falló al configurar Gradle (pendientes); `main` está abierta por decisión del proyecto.

## 2026-11-28 · uniones-portables · análisis

- **Constitución §5.2 («no restaurar nada sobre una app sana»):** aclarada por el usuario: trata del diagnóstico de «datos borrados», no impide una prueba deliberada de restauración con copia previa verificada y validación propia. *Quién:* el usuario. No se edita la constitución.
- **`kaizen-sources` (`push --force`, release):** operación del plan de equipos con su propia validación, copia previa del repositorio y `--force-with-lease`; **no** es criterio de la especificación. *Quién:* el usuario.
- **Ficheros ajenos:** la lectura de reglas de otro equipo conserva los topes de la importación actual y rechaza entero lo que no cumpla (T004, T005, T014).
- **El `--force` de `kaizen-sources` no contradice la constitución §5.1** (que habla de `ship.js` y del repositorio de la app): es otro repositorio y una petición expresa del usuario.
