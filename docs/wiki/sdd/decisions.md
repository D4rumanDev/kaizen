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
- **Decisiones de las dudas de AniList entre equipos (15-dic, borrador):** se parte de que viajan solo las decisiones del usuario («sí» y «no»), manda la más reciente y el deshacer viaja con lápidas de `Removals`. *Quién:* el usuario respondió «si» a empezar con esas recomendaciones; **cada una está pendiente de confirmar en `clarify`**. Ver `specs/decisiones-dudas-entre-equipos.md`.
- **Dudas entre equipos, decisiones del usuario (15-dic):** en empate gana «no»; deshacer viaja con lápidas; la decisión vale por ficha y conserva su origen de decisión del usuario; **un «no» rechaza un anime concreto** (uno distinto que se proponga después se pregunta de nuevo, cambio del comportamiento actual); los pares contrarios con fecha no fiable vuelven a ser duda. *Quién:* el usuario. Falta decidir cómo se aplican los 193 «no» antiguos, que no guardan el anime rechazado.
- **Dudas entre equipos, «no» antiguos (15-dic):** se descartan: no viajan y dejan de contar como decisión (no guardan el anime rechazado); sus fichas se vuelven a verificar con las herramientas de revisión. *Quién:* el usuario («descarta los no y lo volvemos a verificar con las nuevas herramientas»). *Interpretación por confirmar:* que dejen de contar sin borrarlos sin copia previa.
- **Dudas entre equipos, «no» antiguos (15-dic, sustituye a la línea anterior sobre «descartar»):** se **eliminan** (193 en la Shield, 30 en la tele, 10 en la tableta) por si tienen errores, con copia verificada y recuento previos; los enlaces automáticos y los «sí» se mantienen; una ficha puede acumular varios «no». *Quién:* el usuario. Por confirmar: que una ficha enlace con un solo anime.
- 2026-12-15 — el usuario aprueba la especificación `decisiones-dudas-entre-equipos` (28 criterios). No autoriza borrar datos: cada eliminación pide su validación expresa.
- 2026-12-15 — plan de `decisiones-dudas-entre-equipos`: registro de decisiones por ficha y anime y fichero compartido propio (`kaizen-anilist-decisiones.json.gz`), sin tocar el de enlaces; «deshecho» sin caducidad **en lugar de las lápidas de `Removals`** (caducan a 90 días y se indexan por ficha), desviación de la decisión del 1-dic; interruptor de aplicación apagado por defecto y limpieza de «no» antiguos solo con orden expresa.
- 2026-12-15 — plan de `decisiones-dudas-entre-equipos` revisado por un auditor independiente: la guardia de escrituras automáticas vive en un único punto (`AnimeFuenteStore`) y degrada `APLICADO` a `PENDIENTE`; el «no» nuevo no deja fila de usuario; fecha efectiva = min(fecha, `vista` local fijada una vez) con orden (fiable, fecha). **Se descarta Lamport** (decisión del 28-nov para uniones portables) en este plan porque propagaría fechas futuras.
- 2026-12-15 — el usuario **acepta la desviación** del plan de `decisiones-dudas-entre-equipos`: el «deshecho» va en un registro propio y no en las lápidas de `Removals` (excepción a la decisión del 1-dic y a la constitución §4.5, porque las lápidas caducan a los 90 días y se indexan por ficha). Se corrigen además los hallazgos F2 a F9 del análisis: `undecided` tiene camino de aplicación, el interruptor exige confirmación de copia, T010 depende de T008.
