---
title: Pendientes
type: note
tags:
  - kaizen
  - pendientes
updated: 2026-12-31
---

# Pendientes

Lo que queda por hacer o decidir; lo hecho va a [log.md](log.md) y se borra de aquí. **Forma:** cada punto, 3 líneas como máximo y una sola acción; el texto largo va al log o a `docs/`. Cada cambio pasa por `node tools/ship.js check`, auditoría del SHA y `publish`; lo que toca datos del usuario lleva copia previa verificada y validación expresa.

El 1-dic se limpió esta lista (la réplica a Basic Memory quedó al día: 25 de 25 documentos, sin error) (ver la entrada de ese día en el log): lo obsoleto del reagrupado antiguo, lo ya hecho de la 6.3.x y lo instalado el 29-nov salieron de aquí. Lo anterior al 27-nov está en `backups/docs-20261127-antes/pendientes.md`.

## 6.3.12 (31-dic)

- [ ] Con el mando: una ficha de JKAnime muestra las categorías y «AniList: dudosas» responde y avanza.
- [ ] JKAnime: año, estado, estudio, episodios y puntuación siguen buscando el formato antiguo de la web (`jkanime.json`).
- [ ] Subir `kaizen-sources` (commit hecho en `sources-repo/`; el push lo ejecuta el usuario).

## Portadas fuera de las tarjetas (29-dic; instalada en la Shield)

- [ ] Con el mando: en el reproductor la portada redonda de la serie sale al momento; mirar también la fila de capítulos y «Seguir viendo».
- [ ] Con el mando y el modo parental: comprobar que el botón del reproductor, «Seguir viendo», relaciones y unidas desenfocan una serie sensible.
- [ ] Con el modo parental: comprobar en frío que una serie para adultos no se queda nítida (arreglado en `Cover`); puede verse un destello nítido antes de que se lea AniList.
- [ ] Decidir (usuario): siguen sin desenfocar el fondo de la ficha, los capítulos sin captura, el diálogo de unir y la relación que solo está en AniList.
- [ ] Decidir (usuario): en series antiguas no favoritas la tarjeta borra la copia WebP y la portada se vuelve a bajar fuera de ella.

## Menú lateral y Recientes (23-dic, v6.3.11 publicada: commit `4db02bf1d`; instalada en la Shield)

- [ ] Con el mando: desplegar el menú desde el contenido y comprobar que el foco sale en blanco, y que al arrancar «Inicio» se queda en azul (solo se vio el arranque por captura).
- [ ] Recientes (6.3.10, `f23f53e`): confirmar en la TV que con series nuevas el orden ya no se desordena (causa por hipótesis; las entradas del mismo día pueden reordenarse una vez).
- [ ] Decidir (usuario): el blanco sobre el azul del menú da ≈4,5:1 (mínimo AA); aclarar el azul solo si molesta.
- Descartado (22-dic): paralelizar `downloadSpanish` (Animeoteca ya serializa con `Mutex` y un segundo entre peticiones; ver `log.md`).

## Dudas de AniList: revisión del 15-dic (commits locales sobre `adf7a2a`, sin push; instalada en la Shield)

- [ ] Abrir «Dudas de AniList» con el mando y comprobar que se descartan solas las 10 de menos del 50 % medidas en seco y que el marcador desplegado no tapa filas (`tv.js series --shot`).
- [ ] Ver en pantalla un 100 % retenido: debe decir «Tienes un «No» o «por decidir» guardado».
- [x] Dudas de AniList: comparar con las fichas ya enlazadas a ese anime (hecho el 16-dic: campo «Enlazadas» y sus nombres como nombres del anime; falta medir cuántos veredictos cambian).
- [x] La cola de dudas subió de 40 a 259 el 16-dic ≈12:55 porque monoschinos y verani pasaron a «activa» (antes desactivadas y filtradas por `onlyActive`); su catálogo se recorrió entero (monoschinos 4 454 de 4 468, verani 1 191 de 1 194). No es un fallo del refactor.
- [ ] AnimeGratis: la web tiene ≈5 928 series (494 páginas de 12) y el catálogo solo 3 548 (`tv.js catalog`: faltan 2 395 de las 5 943 del libro). Causa: la web pide verificación también en el directorio y el recorrido falla a mitad (ver log.md). Sin ficha local la duda se juzga más estricta. Acción del usuario: pulsar la tarjeta «Verificar animegratis.net» en Inicio y dejar correr el recorrido; después `tv.js catalog` (deben faltar 0). El recorrido cortado ya sigue donde se quedó (en memoria, 2 h).
- [ ] Decidir (usuario): si una serie sin catálogo con un solo dato duro distinto y menos del 50 % (new-prince-of-tennis, gundam 0083) debe descartarse como las del catálogo.
- Revisado y sin cambio: Shin Koihime 88 % es una duda real (AniList #15095 es el «Omake» del OVA, sinónimo casi igual; el OVA es #7774); el peso del formato (−25 %) solo interviene en 9 de 126 dudas y todas parecen entradas distintas.

## Decisiones de las dudas entre equipos (15-dic, publicado en `origin/main` `adf7a2a`; Shield con la aplicación encendida y los 193 «no» antiguos limpiados)

- Shield: probar a mano la duda «no» y «deshacer» con el mando; comprobar en la siguiente sincronización que sube `kaizen-anilist-decisiones.json.gz` (el registro de hoy trae un `E02` de SMB: la carpeta no respondía).
- Tele y tablet: instalar por su propia sesión (nota de reglas leída), copia verificada, `tv.js decisions` (hay que apuntar su dispositivo), `enable` y `clean` con orden expresa. Detalle en el informe de verificación.
- Anotado: `restoreMissing` sin cablear sin filtrar «no» antiguos; `regroup()` fallido sin reintento; prueba instrumentada de la migración 8→9 con `MigrationTestHelper`.

## Marcador del parecido (11-dic, `3934779` en `main`, sin push; instalado en la Shield)

- [ ] Reconocer la misma carátula con marco o título impreso (medir antes con `tools/audit/caratulas.py`).
- [ ] Ver con el mando una serie con 6 o más restas: puede cortarse algún nombre.

## La carátula resta (11-dic, `afcd0cf`, publicado en `v6.3.6`)

- [ ] Ver en la TV una duda con «Carátula igual» y otra con la resta: el número no debe moverse.
- [ ] Comprobar si las dos parejas vistas (con marco y con título impreso) se reconocen ya.
- [ ] Menor: si la serie no está en el catálogo, el marcador queda sin color.

## Actualizador (12-dic, `6.3.7`, sin publicar)

- [ ] Auditar y publicar `v6.3.7` (la `v6.3.6` lleva la versión 271 y no se instala).
- [ ] Probar en tablet y BRAVIA: copia en Descargas, permiso en Android 9 y borrado tras instalar.
- [ ] Comprobar que `release.js` rechaza una etiqueta que no coincide con `versionName`.

## Lote del 10-dic (calidad por servidor, badges, SMB, `REMOVE`)

1. **Ver en la TV** (instalado `7dbfa14` el 11-dic): icono Buscar arriba, badge de «Fuentes», foco, y Estadísticas › Calidad con el mando. El menú abierto de 180 dp ya se vio.
2. **Comprobar la medida:** tras ver más de 1 minuto de un capítulo, la pareja fuente y servidor aparece en Calidad.
3. **Ver en la TV** (lote del 11-dic, `0cb66c0` publicado e instalado): Configuración › Ayuda con el mando, «Carátula igual» en una duda y un vídeo de Streamtape.
4. **Ver en la TV** (`66774e0`, instalado el 11-dic): Estadísticas › Conexión, apartado «De tu red, tu operador o sin comprobar»; y, tras un partido o un dominio filtrado, que salgan E23, E29 o E30 sin subir el porcentaje de fallos.
5. **Limpieza menor:** `CloudflareLogo` (`SourcesPage.kt`) no tiene llamadores; un comentario de `KaizenSettings.kt` dice que la lista de bloqueos se lee «al abrir Fuentes».

## Uniones portables (6.3.0: T022 a T025 aprobadas el 1-dic; T023 hecha, el resto parcial)

Estado por tarea en [sdd/progress/uniones-portables.md](sdd/progress/uniones-portables.md). Cada paso en un equipo pide su validación expresa y, si es de riesgo, copia previa verificada.

1. **Verificación en la Shield (T024), casi cerrada el 1-dic:** 0 grupos sospechosos (reconstruido en el PC), 0 `FATAL`/ANR, copia `backups/tv-2026-12-01/`. Faltan: comprobar con el mando las pantallas de T017 (Series unidas, Dudas de AniList, ficha unida, menú de la ficha) y decidir el `SPLIT` de prueba (sin forma de deshacerlo: omitido) y `kaizen-estados-99b1df70` (7 favoritos y 57 vistos). Informe en `sdd/verifications/uniones-portables-2026-12-01.md`.
2. **Enlaces de AniList que no convergen (AC5):** BRAVIA 9916 series con 25713 enlaces, Shield 9599 con 26031 (29-nov). Repetir la comparación con copias nuevas de las dos.
3. **BRAVIA desde cero (T025, AC13):** copia previa verificada, desinstalar, instalar el APK del release; variante A (sin repositorio) y luego B (con él). Hoy solo se actualizó encima.
4. **Semillas de `kaizen-sources`:** regeneradas y publicadas el 23-dic (commit `537085e`, desde la copia `backups/tv-2026-12-23`: 9335 series, 26194 enlaces, solo campos neutros, sin datos personales). Sin comprobar: que la app acepte la firma (`SpecSources.PUBLIC_KEY`) y que ya no haya enlaces del incidente de las 11:46 del 29-nov (383 en las del 29-nov). Un commit normal basta; `--force` solo si el usuario lo confirma, con copia espejo y `--force-with-lease`.
5. **Ajustes de la Shield aislada (28-nov):** el 29-nov se activó `sync_auto`; `repo_descargas`, `smb_auto` y `smb_descubrir` seguían en `false`. Valores de hoy sin comprobar (`tv.js setting`); `repo_descargas true` solo tras el punto 4.
6. **Restauración sin probar (AC14):** la vuelta atrás aceptada (R2: desinstalar, instalar la 6.2.22 guardada, restaurar copia) no se ha ensayado; necesita validación propia.

## Sincronizar con el NAS

1. **La Shield no llega al NAS** (`SmbException … 0.0.0.0<00>/<IP_NAS>`, 29-nov; la BRAVIA sí). Copiar algo con «Copia de seguridad › Carpeta de red» cuando el NAS responda (tras la 6.3.1, sin las tablas de Picnic) y mirar el registro.
2. **Después:** bajar los `kaizen-estados-*` a `backups/nas-despues-<fecha>` y comprobar que no hay uniones nuevas; si el túnel WARP está subido, comprobar también que la NAS sincroniza (la red local ya va fuera del túnel).

## Conexión con LaLiga (29-nov)

1. **Desvío de IP de Cloudflare:** medido en la Shield; falta la BRAVIA (ya tiene el release) y la medida con el partido terminado. `animeav1`, `animeflv.ar`, `monoschinos` y `mp4upload` comparten IP bloqueadas (`188.114.96.5` y `.97.5`).
2. **WARP:** falta medirlo en la Shield y, solo después de medir que los servidores de vídeo bloqueados están en Cloudflare, limitar `AllowedIPs` a sus rangos.
3. **Servidores de vídeo muertos:** `uqload.is` y `mixdrop.ps` dan NXDOMAIN con todos los DNS; actualizar las especificaciones de `kaizen-sources` (publicar fuera: validación expresa).

## Por hacer

0. **Sin ver en pantalla tras la 6.3.5:** carpeta de red, revisión de AniList y visor del registro (refactorizados). Funciones largas que quedan: `LandingScreen` (144), `ArrangeDialog` y `SettingsPanel` (foco y teclado; hacerlas solo con la Shield libre). La tableta sigue en la versión anterior.

1. **Sugerencias en la búsqueda:** recientes sin texto y títulos del catálogo propio al escribir, todo local. Plan aprobado en [plan-titulos-y-sugerencias.md](plan-titulos-y-sugerencias.md), §2; sin empezar.

## Bloqueo de LaLiga y vídeo (2-dic, publicado en la 6.3.5, `0220e51`)

Detalle en `log.md`. **Publicado (6.3.5, auditoría aprobada) e instalado en la Shield**; el desvío está comprobado solo, sin túnel. Falta: probar un capítulo real (mp4 y HLS, avanzar) durante un bloqueo, mirando las líneas «Bloqueos», y comprobar que `media3-datasource-okhttp` va bien con OkHttp 5.5.0. Los extractores con WebView siguen sin pasar por el desvío.

## Tablet y reproductor (8-dic)

**8-dic:** commit `8debc74` en la rama local `tablet-reproductor` (worktree `.worktrees/tablet-reproductor`, avance simple desde `997ad32`). `ship.js check` en verde (SHA `5e7227b3`), auditoría de `auditor-bee` aprobada en la segunda ronda (la primera halló el bloqueante de la hora futura, corregido). **Sin publicar:** el guard no deja hacer `git push` desde la sesión; lo ejecuta el usuario en persona: `git push origin tablet-reproductor:main` desde el worktree (después, en la carpeta principal, `git merge --ff-only origin/main`). **Instalado en la Shield** (6.3.5 con este código, mismo versionCode 271, `-r -f`, sin FATAL ni ANR); sin copia nueva porque «Control por ADB» estaba desactivado. Faltan: verlo en la tablet (giro, pantalla completa, toque en el aviso) y en la Shield, probar la sincronización de ajustes con dos equipos, e instalar en la tablet y la BRAVIA (avisar antes). Conocido y sin arreglar: una copia de ajustes aceptada con la hora hasta 5 min adelantada puede ganar a una edición local hecha en esa ventana.

1. **Saltar intro (hecho en código, sin probar):** el botón ahora salta hasta el final del opening de AniSkip aunque se pulse antes de que empiece (`Times.toOpeningEnd`); solo usa el salto fijo de 85 s si AniSkip no aplica (sin `idMal`, sin datos, duración que no cuadra ±15 s o tramo sin duración). Falta contar en `debug.jsonl` («AniSkip») cuántos capítulos caen al salto fijo y por qué; un tramo sin `episodeLength` hoy se descarta (decisión de seguridad: cortes distintos del mismo capítulo).
2. **Pocos cierres de AniSkip:** esperado (hay menos `ed` que `op`, y el cierre exige duración que cuadre y segunda mitad). Medirlo con el mismo recuento.
3. **Ajustes entre equipos (hecho en código, sin probar):** `SettingsShare`, un fichero `kaizen-preferencias-<id>.json` por equipo en la carpeta de sincronización; gana el cambio más reciente. Viajan solo los de comportamiento (`SYNCED`: salto de opening, AniSkip, velocidad, reanudar, servidor preferido, calidad, reloj) y la disposición (fuentes, menú, botones). Casilla «Sincronizar también los ajustes» (`sync_ajustes`, activada). Un equipo nuevo adopta lo que haya; antes de aplicar se guarda una copia local. Falta probarlo con dos equipos.
4. **Descarga del reproductor (sin tocar, falta medir):** un solo flujo, búfer de segundos con tope por RAM (48 MB en equipos justos), sin `SimpleCache`, sin precarga del siguiente capítulo. «Se vuelve lenta tras abrirlo»: recoger con el panel de depuración y `debug.jsonl` el «Búfer/red/cortes» de un capítulo largo antes de cambiar nada. Candidatos: caché en disco (ojo con el disco lento), precarga del siguiente capítulo, subir el tope del búfer.
5. **«Nova repo»:** el README de `nova-video-player/aos-AVP` solo dice que usa un motor propio en C (FFmpeg, dav1d); falta saber qué se quería revisar.
6. **Favoritos y «Mi lista»:** decidido el 8-dic: Favoritos se queda como está.
7. **Dudosas por debajo del 50 % (hecho en código, sin probar):** `REJECT_BELOW` 0,25 → 0,50 y se descarta con cualquier número de datos distintos (antes exigía dos). Ojo: descartar es «no se vuelve a preguntar»; un título con año distinto y parecido 45 % pasa a descartarse. Contar con `ANILIST_AUTO` sin `apply` cuántas caen antes de aplicarlo; pruebas ajustadas (`ParecidoRejillaTest`, `SourceTests`).
8. **Icono «visto» que a veces falta (15-dic: causa hallada, arreglo y salida que mata el proceso en el commit local `91eddb6`, instalado en la Shield, sin verificar con el mando):** `AppExit.exit` cancelaba los hijos de `AppScope` y dejaba el proceso vivo; `SeenChapters.all` (`stateIn(AppScope, Eagerly)`) dejaba de seguir a Room para siempre y las tarjetas de los capítulos vistos después de salir y volver no llevaban check. Evidencia: 113 anotaciones en un solo proceso (el del 12-dic, 37 ráfagas, la primera a las 19,9 h), 0 en los otros 13; `tools/stale-cards.py`. Arreglo: `SeenChapters.scope` propio + `SeenChaptersTest`. **Pendiente de verificación en la TV:** instalar, salir con Atrás dos veces, volver, ver un capítulo y comprobar el check; y tras unos días `python tools/stale-cards.py` sobre un `debug.jsonl` nuevo no debe dar anotaciones. Las hipótesis anteriores (seriesId 0, uniones, `WhileSubscribed`) quedan descartadas por el registro: el id coincidía y el registro estaba en la base. Si tras instalar siguen saliendo, ampliar el detector con el tamaño del conjunto y la hora de su última emisión.

## Autoactualización de la BRAVIA (8-dic, revisada)

La BRAVIA (`<IP_RED_TV>:5555`, Android 9) **sí se autoactualizó el 1-dic** (6.3.2 → 6.3.3 a las 12:47: «Paquete verificado… se pasa al instalador»; firma y permiso en orden). El único fallo registrado después (6-dic 10:35, «No se pudo mirar GitHub») coincide con un corte real: «Android no ve ninguna red con salida» (8 cortes desde el 29-nov, de 1–2 h casi cada noche y uno de 47 h hasta el 8-dic 09:54; hoy `ping` a GitHub funciona y la hora es correcta). `UpdateChecker` llama a GitHub sin pasar por `NetworkState`. Instalada a mano la 6.3.5 con este código el 8-dic 12:04 (copia previa `backups/tv-2026-12-08`). Pendiente: (1) la comprobación solo se lanza 20 s tras arrancar la app (la de la BRAVIA lleva días viva): lanzarla también al volver Internet (`NetworkState.onRecovered`) y al abrir el diálogo; (2) `UpdateFlow.run` repite la petición a GitHub y su fallo dice «No se pudo mirar GitHub» aunque la causa sea que no hay red: decir «sin Internet» y reintentar; (3) averiguar por qué la BRAVIA pierde la red cada noche (reposo de la tele, HA o AdGuard; fuera de Kaizen); (4) probar la autoactualización de verdad exige publicar una release mayor que la instalada (6.3.6).

## Aviso de «pulsado» (2-dic, publicado en la 6.3.5)

Detalle en `log.md`. Falta verlo con el mando y con el dedo en la tableta (tarjetas, menú lateral, botones; que el azul se note y no moleste), decidir el sonido de clic (la tableta lleva la versión anterior). Medir el coste en listas largas.

## Nombre de la fuente en el emparejado (1-dic madrugada, publicado en la 6.3.4, sin instalar)

Detalle en `log.md`. Release v6.3.4 (`390070aa9`), auditoría aprobada con recomendaciones: asertar la lista real de `titles` en la prueba `el nombre de la fuente se juzga…` (hoy solo compara un tamaño); `timeRows`, `speeds`, `TimeRow` y `Speed` solo se usan en pruebas hasta mostrarlos en Estadísticas; comentar que `VerdictKey` no lleva la fuente (válido mientras solo se guarden veredictos decididos por el slug); `?.let { it }` sobra en `AnilistReviewTabs`; `preferredName` lee las estadísticas en cada llamada (cachear si se usa al recomponer); la pantalla de dudas con el bloque de parecido encima de los botones sigue sin verse con el mando. Falta: contar con `ANILIST_AUTO` sin `apply` cuánto cambia (la última cuenta salió con AniList sin respuesta, 336 de 340 «sin datos»: comprobar antes el DNS de AniList en la Shield), decidir `AnilistMatcher.VERSION` y avisar antes de instalar.

## Cambios del 1-dic noche, en la Shield sin publicar (parecido con vacíos, orden por estadísticas, tiempos)

Detalle en `log.md` (2026-12-01 noche). Pendiente: probarlos con el mando (dudas de AniList; que Filemoon no salga primero); **commit, subir versión (6.3.4), auditoría y release**; mostrar los tiempos de respuesta en Configuración › Estadísticas y usarlos como segundo criterio de orden (entre sanos, el más rápido); decidir si subir `AnilistMatcher.VERSION` por las palabras de formato nuevas; contar con `ANILIST_AUTO` sin `apply` cuántas dudosas acepta, descarta o pregunta la escala nueva (episodios al 40 %); aserción sobre `toAccept` en `ParecidoRejillaTest`.

## Puntuación única del parecido (1-dic): publicada en la 6.3.3 e instalada en la Shield (falta verla con el mando)

**Hecho el 1-dic:** push (origin/main = `4b6289680`), release v6.3.3 (hash verificado) e instalación en la Shield (proceso en marcha, sin FATAL ni ANR). Copia previa en `backups/tv-2026-12-01-1144`. Auditoría independiente: aprobada con recomendaciones (sin bloqueantes). Recomendaciones abiertas: aserción sobre cuántas aceptaciones nuevas hay (`toAccept`), spec con 75 %/25 % en una línea (es 65 %/25 %), aclarar si «descartado» se vuelve a preguntar. Las líneas 1 y 2 de abajo ya están hechas salvo la de instalar en otras teles (BRAVIA y tableta no autorizadas).

Spec, plan y análisis en `sdd/` (`puntuacion-unica-anilist`). Parecido que empieza en 100 % y solo resta, con desglose y límite por datos que faltan; el nivel del emparejado y los enlaces no cambian.

1. **Verlo en la tele con el mando:** «Dudas de AniList»: la línea «Resta…» y «Máximo N %…», y que ningún porcentaje pase de 100.
2. **Descartes:** la escala nueva descarta más que la de antes (descartar = «no se vuelve a preguntar»). Contarlo con las dudosas reales (`ANILIST_AUTO` sin `apply` solo cuenta) antes de dejarlo correr con `apply`.
3. **Fase aparte (decisión tuya):** aplicar esta escala a los niveles seguro/probable/dudoso (`AnilistMatcher.VERSION` 4 y repetir el emparejado). Los 190 «seguro» que cambiarían están en `sdd/verifications/escala-puntuacion-2026-12-01.md`.
4. **Limpieza:** 14 imports sin uso de la entrega anterior en `TextEditDialog.kt` y `VerifySourceDialog.kt` (`code_graph.py unused`).

## Comprobar en la tele con el mando

1. **Menú de la ficha y diálogos unificados (`516d241`, instalado solo en la Shield):** menú lateral de la ficha, diálogos de texto, registro, carpeta de red, verificar fuente, orden del menú y «Arreglar conexión» en «Fuentes».
2. **Títulos que se desplazan (6.3.2):** esperar el retardo con el foco quieto; sin movimiento con «Animaciones: desactivadas». Visto en la tableta, no con mando. De la auditoría, sin hacer: limpiar la selección al volver del reproductor o tocar fuera y hacer obligatorio `CardActions.ficha`.
3. **Registro en la tableta (6.3.1):** abrir «Ver el registro» y comprobar que la última anotación se ve (sin confirmar por el usuario).
4. **Tableta (6.2.22):** deslizar desde el borde izquierdo (menú) y el derecho (panel de orden) y en sentido contrario, sin chocar con «atrás» ni con filas que se desplacen; elegir un orden en Recientes, cerrar la app y ver que sigue.
5. **Película a medias (6.2.19):** salir al 30-40 % y ver que sigue «Viendo» y en «Seguir viendo»; verla entera y ver que pasa a «Completada».
6. **«Mejores» desde AniList (6.2.17):** recorrer «De siempre» y «En emisión» buscando repetidos, probar sin red, ver por qué «Black Clover 2nd…» sale COMPLETADA en «En emisión»; plazo de 25 s justo si compite con AniList; origen de los E16 de poca memoria (28 en el registro).

## Diagnóstico y rendimiento

1. **[Aplicar y medir las siguientes fases de rendimiento](plan-rendimiento-refactor.md):** medir «Series parecidas»; medir en Shield la carga por lotes de nota/año al ordenar (aplicada en 6.3.8); medir Recientes antes de mover su cálculo fuera de composición. También faltan el tiempo/llamadas del barrido AniList, consultas por página y revisión visual con mando. No cambiar candidatos sin demostrar equivalencia.
2. **«Demons' Crest» E5 sin check en Recientes tras horas con la app abierta:** misma causa que el punto 8 de arriba (conjunto de vistos congelado tras salir de la app; 15-dic). Antes: causa sin reproducir. El APK lleva el detector temporal `StaleCardCheck` (`SeenFilter.kt`) y el bloque de `demons-crest`; si pasa una semana sin recaída (hacia el 4-dic) quitarlos; si vuelve, leer «Tarjeta desfasada» en `debug.jsonl`.
3. **App cada vez más lenta al navegar:** la memoria no crece. Falta medir fotogramas lentos y CPU con la pantalla de series abierta (`dumpsys gfxinfo app.kaizen`). Sospecha sin probar: `SeenIndex` se rehace con todos los vistos en cada cambio (`MainPages.kt`).

## Menores

1. **Instalar la 6.3.2 y `516d241` en la BRAVIA y la tableta** (comprobar antes la versión instalada; avisar antes de instalar).
2. **Temporadas separadas:** la regla de uniones separa temporadas (Black Clover + Black Clover 2nd) porque son animes de AniList distintos; decidir si es lo que se quiere.

## Documentación

0. **Sin seguimiento en git:** `propuesta-uniones-portables.md` y `plan-uniones-portables.md` (enlazados desde el índice) nunca se añadieron; decidir si se versionan.
1. **Archivar el log por mes** (regla del 5-nov: en `log.md` solo el mes en curso): hoy tiene todo noviembre en unas 1230 líneas; hacerlo con el cambio de mes, sin romper enlaces a `log.md`.

**Actualización 8-dic tarde (commit `a7c28ae`, en origin/main, instalado en Shield y BRAVIA sin FATAL ni ANR; copia BRAVIA `backups/tv-2026-12-08-1122`):** hechos (1) al volver Internet se reintenta la comprobación (`NetworkState.onBack` → `UpdateChecker.checkAfterOutage`, respeta las 24 h y el ajuste) y (2) el mensaje dice «Sin Internet ahora mismo» si fue por red; además `settingsSeenAt` en SettingsShare. Siguen abiertos (3) y (4). Recomendaciones del auditor sin hacer: `Mutex` en `UpdateChecker.check` (arranque y recuperación pueden coincidir y avisar dos veces); mínimo de unos minutos entre reintentos si la red oscila; con modo manual sin conexión el texto «Sin Internet» no es exacto; la mitad `mode="off"` de la prueba de `checkAfterOutage` es redundante. Sin probar con el mando/tableta: giro, pantalla completa, toque en saltar, sincronización de ajustes entre dos equipos.

**Icono «visto» (8-dic, commit `e4ad6b2`, sin push ni instalar):** el registro «Tarjeta desfasada» de la Shield (13) y la BRAVIA (12) repite siempre el patrón: último capítulo visto de la serie, id de serie correcto, la base lo tiene visto y el conjunto en memoria no, en ráfagas del mismo segundo al volver a la pantalla. Causa más probable (inferida, no reproducida): `SeenChapters.all` con `WhileSubscribed(5 s)` conserva un conjunto viejo al quedarse sin suscriptores y las tarjetas pintan con él antes de que Room re-emita. Arreglo: `SharingStarted.Eagerly`. **Pendiente de verificación:** tras instalar, ver capítulos y volver a Recientes; no deben salir entradas nuevas de «Tarjeta desfasada» en `debug.jsonl` (dejar el detector una semana, como dice su comentario). Si salen con `el conjunto de vistos lo contiene=true` o con otro id de serie, la causa es otra (carrera de `SeriesLedger`, `seriesId` 0 o desajuste del número). Ventana residual: volver antes de que Room emita tras guardar el capítulo.

**Medir el reproductor (8-dic, commit local, sin push ni instalar):** `PlaybackDebugInfo.closeSession` escribe en `debug.jsonl` (categoría «Reproductor») un resumen por reproducción al cerrarse: servidor, enlace, arranque, cortes del búfer y espera, fotogramas perdidos, red, búfer ajustado/cargado, visto, decodificador y fallos. Siguiente: tras unos días de uso, leer esas líneas en Shield y BRAVIA y decidir (1) resolver antes el siguiente capítulo, (2) `SimpleCache` en disco, (3) separar mínimo y máximo del búfer (hoy `setBufferDurationsMs(bufferMs, bufferMs, …)`). Recomendaciones del auditor sin hacer: formato `"%.1f"` en la espera; extraer una función pura de formato para probarla sin Android; usar `rebufferMsAt(now)` por si se cierra en mitad de un corte; reiniciar `videoDecoder` y `bandwidthBps` al cerrar. Aparte: en la Shield sale `E02 SmbException … <IP_NAS>` a los ~19 s de cada arranque (carpeta de red, no el reproductor).
