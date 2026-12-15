---
title: Plan de actuacion - uniones de series portables
type: note
tags:
  - kaizen
  - plan
  - uniones
  - sincronizacion
updated: 2026-12-01
---

# Plan de actuación: uniones de series portables

Desarrolla [propuesta-uniones-portables.md](propuesta-uniones-portables.md). Estado a 1-dic-2026: **etapas 0 a 5 hechas** (con la prueba de restauración omitida por decisión del usuario), **etapa 6 parcial**, **etapas 7 a 10 sin hacer** (la BRAVIA se actualizó encima, no desde cero); el detalle por tarea está en [sdd/progress/uniones-portables.md](sdd/progress/uniones-portables.md) y el hilo cronológico en «Registro de ejecución». El usuario aprobó T022 a T025 el 1-dic. Cada paso que cambia algo nombra componente, equipo y efecto; los que tocan datos del usuario o publican **necesitan validación expresa propia** (marcados con 🔒) y copia previa verificada. Un paso no enumerado o cuyo efecto cambie necesita nueva validación.

## Alcance

- **Solo la Shield.** La BRAVIA no se toca hasta la etapa 9 (queda con la 6.2.22, sin cambios).
- La Shield queda **aislada de toda entrada de datos** mientras dura la prueba (etapa 0).
- El orden de lo que viene después lo marca el usuario: verificar en la Shield → actualizar `kaizen-sources` con `push --force` → borrar Kaizen en la BRAVIA y reinstalarlo de cero.

## Etapa 0 · Aislar la Shield (hecha el 28-nov)

Efecto: la Shield no recibe datos de la NAS, de `kaizen-sources` ni de la carpeta de red mientras se prueba.

| Ajuste (Shield) | Antes | Ahora |
|---|---|---|
| `sync_auto` (sincronización de estados) | true | **false** |
| `repo_descargas` (descargas de `kaizen-sources`) | true | **false** |
| `smb_auto` (copias a la carpeta de red) | false | **false** |
| `smb_descubrir` (búsqueda de la carpeta de red) | false | **false** |

`smb_url` y `smb_usuario` no se tocan. Verificado con `tv.js setting` (lectura tras escritura). **Revertir** al final: `sync_auto true`, `repo_descargas true` (tras decidir lo del repositorio privado, ver «Riesgos») y los otros dos se quedan como estaban.
La BRAVIA sigue con `sync_auto=true` y puede seguir escribiendo en la NAS; la Shield ya no la lee.

## Criterios de éxito (escritos antes de empezar)

| Id | Criterio | Cómo se mide |
|---|---|---|
| C1 | **0 ids de serie movidos** al aplicar, en cualquier orden, los dos ficheros de la NAS (`kaizen-estados-b93d5840`, `…99b1df70`) y el estado de la Shield tras el SPLIT | `ReproUnionesTest` adaptado al código nuevo (hoy da 8) |
| C2 | `audit.py groups` a **0 sospechosos** en la Shield (hoy 6) | copia nueva tras migrar |
| C3 | Toda diferencia entre la partición actual y la nueva está en una lista (informe de trazabilidad; el usuario aceptó la pérdida de uniones sin respaldo); solo se esperan las uniones erróneas | informe de comparación sobre `backups/tv-2026-11-28` |
| C4 | Favoritos, vistos, estados y progreso **intactos** (cifras de `STATUS` antes y después; hoy 303 favoritos, 6765 vistos) | `tv.js status` + comparación de copias |
| C5 | **Idempotencia:** tras tres reinicios y un reagrupado forzado, ningún id cambia | comparar ids antes y después |
| C6 | **Importar un fichero antiguo** de la NAS en la Shield (acción `IMPORT`) no crea ninguna unión | `audit.py groups` = 0 y ids sin cambios |
| C7 | Las seis series «dudosas» **no se vuelven a quitar** en cada arranque | registro: sin «Enlaces que no se parecen a su ficha» tras el segundo arranque |
| C8 | Sin colisiones de hash en las 28 280 fichas; vectores de prueba fijos | prueba unitaria |
| C9 | Sin `FATAL EXCEPTION` ni `ANR`; arranque y reagrupado no peores que hoy (Shield: reagrupado 15-34 s) | `tv.js health`, registro |
| C10 | Propiedades: importar dos veces = una; A luego B = B luego A | pruebas unitarias |

## Etapa 1 · Especificación (ASDD) 🔒

1. `specify` + `clarify` a partir de la propuesta: qué hace el usuario, qué obtiene, qué debe respetar, cómo se prueba. Queda en `docs/wiki/sdd/`.
2. El usuario **aprueba la especificación** antes de escribir código. Se deciden aquí: formato de las reglas por ficha, versión de formato de sincronización, qué pasa con las 323 separaciones (una ficha representante por serie, la de menor id hash).
3. `plan` + `tasks` con riesgo por tarea y comprobación escrita de cada una.

## Etapa 2 · Implementación en el repositorio (sin tocar la Shield)

Cada tarea: prueba primero, `ship.js check`, **auditoría independiente** (`auditor-bee`) del SHA, commit. Sin instalar nada todavía. Versión objetivo 6.3.0 (`versionCode` 266+).

| # | Tarea | Prueba que lo demuestra |
|---|---|---|
| 2.1 | `FichaId`: SHA-256 truncado a 64 bits de `fuente\u0000slug`; representación hex; vectores fijos; comprobación de colisiones al cargar el catálogo | C8 |
| 2.2 | Reglas por ficha con tiempo, equipo y lápida; fusión conmutativa e idempotente; lectura del `titles.json` antiguo | C10 |
| 2.3 | **Migración** (función pura): `titles.json` por ids de serie → reglas por ficha; descarta las uniones repetidas; elige la ficha representante | probada con `backups/tv-2026-11-28/kaizen-backup-*.json`: cuenta de reglas antes/después, ninguna separación perdida |
| 2.4 | Agrupado sin memoria (`resolveSeries` sin `idOf`), `separar` como restricción dura al fundir grupos | C1, C3 con las copias reales |
| 2.5 | Id de serie = menor id de ficha; `assign`, `moveSeries`, `followMoves`, `detach`, libro de ids y su copia pasan a ser innecesarios (se retiran en una tarea aparte, cuando todo lo demás pasa) | pruebas existentes de series, adaptadas |
| 2.6 | `ADB SPLIT` escribe `separar` y ya no inventa ids | prueba de la acción; C6 |
| 2.7 | Sincronización: formato versionado sin `groups` ni `fichas`; **ignora** reglas y grupos de versiones anteriores | C6, C1 |
| 2.8 | Enlaces de AniList: quitar = lápida con fecha | C7 |
| 2.9 | `tools/`: adaptar `audit.py groups`, `ReproUnionesTest` y los generadores de semillas (`make-catalog-seed.py`, `make-links-seed.py`) al formato nuevo; documentarlo en `tools/README.md` | ejecución sobre copias reales |

Salida de la etapa: todas las pruebas verdes, `ship.js check` limpio, auditoría «APROBADO» por tarea y **auditoría de conjunto**. Aún nada en la Shield.

## Etapa 3 · Ensayo en el PC con datos reales

Sin tocar la TV: aplicar migración y agrupado nuevos a las copias de `backups/tv-2026-11-28` y `tv-2026-11-28-1150` y los ficheros de `backups/nas-despues-20261127`. Entregar el informe de C1, C3 y C10. El usuario **aceptó** que desaparezcan las uniones antiguas sin respaldo (28-nov, `clarify`): la lista de lo que desaparece se entrega como trazabilidad y se mira, pero no es una puerta.

## Etapa 4 · Copia previa de la Shield 🔒

1. `node tools/tv.js backup` (plan) y, con validación, `--confirm`: copia nueva en la TV y bajada verificada a `backups/tv-<fecha>`. Escribe en la TV y borra las copias caducadas.
2. Guardar además el APK 6.2.22 instalado (para volver atrás) y `titles.json`, `series-ledger.json.gz` y `anilist-links.json.gz` de esa copia.
3. **Probar la forma de revertir antes de necesitarla (decidido el 28-nov):** hoy «restaurar desde una copia» sigue sin probarse (pendientes). Se restaura una copia desechable en la Shield, con validación propia del usuario, y se comprueba que favoritos, vistos y progreso coinciden. Sin esa prueba no se migra.

Forma de revertir: reinstalar la 6.2.22 (`install -r -f`, conserva los datos) y restaurar la copia previa con validación propia (la restauración no se hace sin ella, aunque haya caída).

## Etapa 5 · Instalación y migración en la Shield 🔒

1. Aviso previo: se instala un paquete en la Shield.
2. `ship.js publish` con auditoría (commit y `push` a `main` del repositorio de la app; **sin release de GitHub todavía**) e instalación en la Shield con `tv.js deploy`.
3. Primer arranque: la migración corre una vez. Se registra en `debug.log` cuántas reglas se migraron y cuántas uniones se descartan.
4. **Parada:** si falla la migración, el arranque o hay `FATAL`/`ANR`, se detiene la parte afectada y se pide decisión.

## Etapa 6 · Verificación en la Shield

Criterios C2, C4, C5, C7, C9 con medidas nuevas (copia nueva, `audit.py groups`, `tv.js health`, tres reinicios).
**C6 🔒:** copiar a la Shield los ficheros antiguos de la NAS como ficheros de importación, ejecutar `IMPORT` y comprobar 0 uniones nuevas.
Observación durante un día con la Shield aislada: el catálogo se actualiza solo por las fuentes y AniList; ningún grupo malo reaparece.
Entregable: informe con cada criterio, su medida y su resultado. **El usuario decide si se sigue.**

## Etapa 7 · `kaizen-sources`: regenerar y `push --force` 🔒

Solo con la etapa 6 aprobada.

1. Regenerar desde la copia verificada de la Shield: `tools/make-catalog-seed.py` y `tools/make-links-seed.py` (formato neutro y portable: ya agrupa por id de AniList y no lleva ids locales), `tools/sign-sources.sh`. Firma con `~/.android/kaizen-sources-signing.pem` (no se lee ni se muestra).
2. Revisar el diferencial frente al repositorio actual: nº de series, fichas y enlaces; sin datos del usuario ni IPs.
3. **Copia previa del repositorio remoto:** `git clone --mirror` más un `bundle`, en una carpeta nueva, y comprobar `git bundle verify`.
4. Plan del push forzado: `git push --force-with-lease=<rama>:<sha-comprobado>` (nunca `--force` a secas) a la rama acordada; verificación con `ls-remote`. Reescribe la historia publicada: la copia del punto 3 es la única forma de volver.
5. Nota: si el único objetivo es reemplazar los ficheros, un commit normal basta y no pierde historia. Se usa `--force` porque lo ha pedido el usuario; confirmarlo en este paso.

## Etapa 8 · Release de la versión nueva 🔒

`release.js ship` con la versión auditada: release de GitHub con el APK firmado y su hash (la BRAVIA lo necesita para la instalación limpia). Se publica solo si la etapa 6 pasó.

## Etapa 9 · BRAVIA: borrar y reinstalar desde cero 🔒

1. **Copia previa verificada de la BRAVIA** (`tv.js backup --confirm` con `ADB_DEVICE`), bajada a `backups/tv-<fecha>`, y comprobar que el JSON y el gzip se leen. Contiene 300 favoritos y 6726 capítulos vistos: **desinstalar borra todo**, y restaurar no está probado.
2. Decidir por escrito qué se restaura tras la prueba: nada (prueba limpia pura) o los favoritos y vistos desde la copia.
3. Desinstalar (`adb uninstall app.kaizen`) e instalar el APK de la release (`install -r -f`), abrir, activar «Control por ADB».
4. Dos variantes, decididas el 28-nov, **en este orden**:
   - **A, sin repositorio:** catálogo recorriendo las webs y emparejado con AniList desde cero (`repo_descargas=false`). Se espera a que termine y se mide.
   - **B, con repositorio:** después, `repo_descargas=true` y semillas de `kaizen-sources` (público), para comprobar que dan lo mismo.
5. Esperar a que termine el catálogo y la pasada de AniList; no tocar nada.

## Etapa 10 · Comparación y cierre

- BRAVIA frente a Shield: misma partición de series a igualdad de enlaces de AniList (misma lista de grupos en `audit.py groups`; diferencias explicadas por enlaces distintos).
- `audit.py groups` a 0 sospechosos en las dos.
- Reactivar en la Shield lo apagado en la etapa 0 (con validación) y comprobar que **sincronizar con la BRAVIA no cambia ningún id** (C1 en caliente).
- `docs/wiki/log.md`, `pendientes.md` e `index.md` al día; réplica con `node tools/basic-memory/sync_docs.js`.

## Riesgos y cosas a decidir

1. **`kaizen-sources` es público** (comprobado el 28-nov: `gh repo view` PUBLIC y descargas sin credenciales con 200; contenido sin datos sensibles, un solo commit con correo noreply). Las dos variantes de la etapa 9 son posibles sin abrir nada: A (sin repositorio, `repo_descargas=false`) y B (`repo_descargas=true`, semillas del repositorio). Hay que elegir cuál se prueba, o las dos en orden.
2. **Restaurar no está probado.** Es la única forma de volver tras migrar o tras desinstalar. Se prueba en la etapa 4 o se acepta el riesgo por escrito.
3. **Uniones que desaparecen:** hay que revisarlas una a una (etapa 3).
4. **Nombres de fichas que una fuente cambie** siguen siendo fichas nuevas, como hoy.
5. La BRAVIA seguirá subiendo estados a la NAS con el formato antiguo: la app nueva los ignora; no hay que limpiar la NAS (otro equipo, otra nota de reglas).
6. Cualquier fallo en una etapa detiene esa parte y se pide decisión; no se rodea ningún bloqueo de permisos.

## Registro de ejecución

- 28-nov: etapa 0 hecha y verificada (`sync_auto`, `repo_descargas`, `smb_auto`, `smb_descubrir` a `false` en la Shield).

- 29-nov: etapa 4 pasos 1-2 hechos: copia nueva `backups/tv-2026-11-29/` (`kaizen-backup-20261129-114508.json`: 303 favoritos, 6769 vistos, 18 progreso, 64801 estados, 313 groups; `series-ledger`, `anilist-links`, `catalog-snapshot`) verificada contra `STATUS` de la Shield; APK 6.2.22 instalado guardado (sha256 `bfb71fd4ef1add2b76485f347f60235b5f7f791ae58413fae0f3ef3d0cecf282`).
- 29-nov: **auditoría previa del plan (auditor-bee): NO APROBADO tal cual.** Corregido: `install -r -f` de la 6.2.22 sobre la 6.3.0 NO sirve como vuelta atrás (versionCode 265 < 266, `INSTALL_FAILED_VERSION_DOWNGRADE`; inferencia de Android, no probada aquí). Comprobado por mí: entre 6.2.22 y 6.3.0 no cambia ninguna versión ni esquema de Room (solo comentarios y cableado en CacheDB/UserDB); `RULES_VERSION` pasa de 11 a 12 (recorrido completo del catálogo).
- 29-nov: **decisiones del usuario por escrito.** (1) Vuelta atrás aceptada como **R2**: desinstalar del todo, instalar el APK 6.2.22 guardado y restaurar la copia del 29-nov; se pierde lo hecho después de la copia y el catálogo se reconstruye; no está probada. (2) **A4 omitida** (prueba de restauración con elementos de prueba): el usuario acepta migrar sin haber probado la restauración.
- Condiciones añadidas por la auditoría: instalar con `tv.js deploy --apk` del APK verificado (versionCode 266, misma firma que el instalado), nunca `--build`; vigilar FATAL/ANR más allá de 10 s; copia nueva tras migrar y antes de `IMPORT` y `SPLIT`; nombrar y poder deshacer el `SPLIT` de prueba.
- 29-nov 11:50: **etapa 5 hecha.** 6.3.0 (266, `e50f158`, misma firma) instalada con `tv.js deploy --apk`; migración en 34 s: 9105 → 9593 series, 2016 separaciones, 9 uniones, 28 portadas, 201 reglas huérfanas, 378 series antiguas que ya no se juntan; 303 favoritos y 6769 vistos intactos; reagrupado 14,6 s; 0 FATAL/ANR. Copia posterior: `backups/tv-2026-11-29-1117/`.
- 29-nov: incidente mío: `tv.js series` abrió «Por revisar» y la 6.2.22 enlazó 383 fichas por anime ya confirmado (11:46, después de la copia previa del 11:45). Explica los 10 enlaces dudosos nuevos (películas y especiales enlazados a series de TV); la limpieza (cada 6 h) los quitará.
- 29-nov etapa 6 (parcial): tres reinicios sin repetir la migración (1 ms), reagrupado de 8, 8 y 5 ms, `STATUS` estable, 0 FATAL/ANR. `audit.py groups` **no medido en la tele** (la copia v3 no lleva grupos y la fotografía es del 28-nov): reconstruido en el PC con `PartitionDeCopiaTest` sobre las decisiones y enlaces de la copia nueva: 0 sospechosos de 6107, 0 separaciones rotas; 9583 series frente a las 9593 de la tele (10 enlaces dudosos que la app deja fuera). Pendiente: `IMPORT` de la NAS y `SPLIT` de prueba.
- 29-nov: `IMPORT` de `kaizen-estados-b93d5840.json` (C6): añade 0 favoritos y 0 vistos; copia posterior `backups/tv-2026-11-29-1139/` con 303/6769/18 y `rules` idénticas. `kaizen-estados-99b1df70.json` NO importado: añadiría 7 favoritos y 57 vistos (pendiente de decisión del usuario).
- 29-nov: el usuario pide «proceder con la etapa 7 y reactivar `sync_auto` y `repo_descargas`». **Auditoría previa (auditor-bee): APROBADO CON CAMBIOS.** (1) No publicar las semillas generadas hoy: llevan los 383 enlaces del incidente de las 11:46, entre ellos los 10 dudosos, y ni `make-links-seed.py` ni `make-catalog-seed.py` aplican `AnilistLinkCheck`; la limpieza (`cleanInconsistent`) solo corre al arrancar la app si pasaron 6 h desde la última (11:02), así que hay que reiniciar la app pasadas las 17:02, copiar de nuevo y regenerar. (2) Diferencial listado (cambiados, quitados, `mal` 76→2795, series 9233→8880 con 22685 de 28280 fichas) antes de firmar. (3) No hace falta `--force`: un commit normal basta (lo dice el propio plan). Si se usa, con copia espejo, bundle verificado y `--force-with-lease` con sha. (4) Orden: push de semillas, luego `repo_descargas`, luego `sync_auto` con copia justo antes; el auditor aprobaría con más margen aplazar `sync_auto` a la etapa 10 (la BRAVIA sigue en 6.2.22).
- Estado a las 12:45: semillas candidatas en `tmp_calidad/semillas-29nov/` (no publicar); `sync_auto=false` y `repo_descargas=false` sin cambios; nada publicado.
- 29-nov 12:50: **BRAVIA actualizada encima a la 6.3.0** (decisión del usuario; copia previa `backups/tv-2026-11-29-1150/` con su APK 6.2.22, mismo sha256 que el de la Shield y misma firma). Migración en 227 s: 9043 → 9903 series, 1901 separaciones, 0 uniones, 28 portadas, 628 series antiguas que ya no se juntan; 0 FATAL/ANR. No se hizo la reinstalación desde cero de la etapa 9 (AC13 abierto).
- 29-nov: `sync_auto` activado en la Shield (copia previa `…-1155`); falla al sincronizar con la NAS (`SmbException: Failed to connect: 0.0.0.0<00>/<IP_NAS>`, dos intentos; TCP 445 abierto desde ambos equipos; la BRAVIA sí sincronizó). Sin causa determinada; pendiente de que el usuario mire el mensaje en pantalla. `repo_descargas` sigue en `false`.
- 29-nov 13:22: intercambio por ADB con `IMPORT` de la copia v3 de cada equipo en el otro (la copia de la BRAVIA añadió 1 favorito a la Shield; la de la Shield llevó a la BRAVIA las 124 decisiones que le faltaban; los 7 favoritos y ~57 vistos que cada una tenía de más no entraron: lápidas). Resultado: ambos con 304 favoritos, 6769 vistos y las mismas 2053 decisiones (2016 separaciones, 9 uniones, 28 portadas), copias `…-1233` (BRAVIA) y `…-1233-2` (Shield). Partición reconstruida: 0 sospechosos (6041 y 6107 grupos). Series: 9916 (BRAVIA) frente a 9599 (Shield) porque difieren los enlaces de AniList aplicados (25713 frente a 26031); a igualdad de enlaces la reconstrucción en el PC no es concluyente (las fotografías traen años para distinto número de fichas). AC5 abierto hasta que los enlaces converjan en las teles.
