---
type: spec
title: Spec — Uniones de series portables entre equipos
description: QUÉ y POR QUÉ de que las uniones y separaciones de series sean iguales en todos los equipos y no se deshagan solas.
tags: [sdd, spec, uniones, sincronizacion]
timestamp: 2026-11-28T15:00:00Z
topic: sdd
slug: uniones-portables
status: approved
---

# Spec — Uniones de series portables entre equipos

> Slug: `uniones-portables` · Status: approved · Created: 2026-11-28 · Aprobada por el usuario el 2026-11-28 («apobada, procede con el plan»), incluidas las tres suposiciones de *Points to clarify*
> Inherits: [constitution](../constitution.md)
> Antecedentes: [propuesta](../../propuesta-uniones-portables.md) · [plan de actuación](../../plan-uniones-portables.md) (el cómo, que esta especificación no fija)

## Problem & why

Una serie del catálogo agrupa las fichas de varias webs que son el mismo anime. Dos teles con los mismos datos terminan con series distintas, y las uniones erróneas que el usuario separa **vuelven en horas** (el 28-nov, Dragon Ball Z, High School DxD y Shigatsu wa Kimi no Uso estaban en un solo grupo de 17 fichas en las dos teles, tras haberse separado la noche anterior; medido: 6 y 5 grupos sospechosos de 313, frente a 0 y 0). Se reprodujo con los ficheros reales: aplicar las reglas que el otro equipo dejó en la NAS re-une lo separado (sin ellas, el mismo estado no mueve nada). Además, seis enlaces de AniList se quitan en cada arranque de las dos teles y vuelven, probablemente por la misma vía (no reproducido). Lo que hace falta explicar y evitar es que el resultado dependa de qué fichero llegó y cuándo; la causa de fondo se recoge como suposición en *Points to clarify* y su remedio es cosa del plan.

## Cost of not building it

Cada vez que el usuario separa una unión errónea, la sincronización la deshace; ya van dos limpiezas manuales (27-nov, 56+24 grupos) revertidas en menos de 14 horas. Series distintas se muestran como una sola (favoritos, «Vistos», progreso y puntuación mezclados) y el usuario tiene que repetir la limpieza o apagar la sincronización, que es justo lo que da valor a tener dos teles. Mientras tanto no se puede confiar en ninguna comprobación («0 uniones malas» deja de ser cierto en horas).

## The cheapest alternative

Una mitigación pequeña: descartar al importar las uniones que choquen con una separación local o junten animes distintos de AniList, y hacer que el SPLIT anote sus separaciones. Resuelve el camino observado y reduce la probabilidad, pero deja intactas las causas (ids locales que se traducen, agrupado con memoria, estado derivado sincronizado), de modo que cualquier otro camino de entrada vuelve a producir el mismo fallo. Se descarta como solución única (decisión del usuario, 28-nov, ver *Revisions*) y queda como medida de contención si hiciera falta antes de terminar.

## Goals

- Las uniones y separaciones de series son **las mismas en todos los equipos** con los mismos datos, sin depender del orden de llegada, de la hora, de la velocidad ni del procesador de cada tele.
- **Lo que el usuario separa se queda separado**, venga lo que venga por la sincronización o por un fichero antiguo.
- **Importar lo mismo muchas veces o en distinto orden da el mismo resultado**; un fichero antiguo no deshace una decisión posterior.
- Lo que un equipo envía a otro **significa lo mismo en quien lo recibe**: dos equipos cuya numeración interna sea distinta obtienen las mismas series con las mismas decisiones.
- Los datos del usuario (favoritos, vistos, estados, progreso, portadas elegidas) **no se pierden** al cambiar.

## Non-goals / out of scope

- Cambiar cómo se **empareja una ficha con AniList** (el matcher, sus umbrales, `VERSION`): un enlace de AniList incorrecto que dos equipos aceptan por igual no es un fallo de sincronización (lo cubren las auditorías y la revisión de enlaces).
- Nuevas pantallas, botones o ajustes para unir o separar: el usuario sigue uniendo y separando como hoy.
- Multiusuario o perfiles (decidido: Kaizen es de un solo perfil).
- Limpiar o reorganizar la NAS ni cambiar cómo se guardan allí las copias (otro equipo, otras reglas).
- Cambiar qué fuentes hay, cómo se recorren las webs o el formato de sus ficheros.
- Tocar la BRAVIA o los datos de la NAS durante la verificación: se hace solo en la Shield.
- Añadir «por si acaso»: exportar o importar reglas en otro formato, un historial de uniones visible, deshacer/rehacer de uniones.

## Users & context

El usuario, único, con dos teles (Shield TV y Sony BRAVIA) sincronizadas por una carpeta de red en la NAS, que separa a mano las uniones erróneas y espera que se queden. Quien instale Kaizen en un tercer equipo debe obtener las mismas series que los demás con los mismos datos.

## What the user can do

- Unir y separar series como hasta ahora, desde cualquiera de las teles; la decisión se respeta en el resto de equipos una vez sincronizados.
- Aplicar a la tele, mediante la acción de control por ADB `SPLIT`, una lista de grupos a separar; esa separación queda registrada como decisión del usuario y no se deshace sola.
- Sincronizar, restaurar una copia o importar un fichero antiguo sin riesgo de volver a unir lo separado.
- Solo el propio usuario decide uniones y separaciones: ningún fichero ajeno, copia antigua ni otro equipo puede imponerlas contra una separación posterior suya.

## What result they get

Referencia de resultado que **el usuario aprueba** (a confirmar en `clarify`): los informes de `audit.py groups` sobre las copias reales del 28-nov (`backups/tv-2026-11-28` y `tv-2026-11-28-1150`) son la lista de uniones erróneas conocidas (6 y 5 grupos sospechosos); el resultado esperado es **0 grupos sospechosos** en la Shield tras la migración y que **ninguno reaparezca** tras sincronizar, reiniciar y reimportar los ficheros de la NAS. Las series que se muestran son las mismas en cualquier equipo con los mismos enlaces de AniList. Lo que cambia a la vista del usuario: desaparecen las uniones erróneas y nada más (favoritos, vistos y progreso, tal cual).

## What it must respect

Se ha mirado la constitución y las decisiones guardadas:
- **Constitución §4.2:** la unión es siempre contra AniList, por id; una ficha solo se une a otra si enlazan al mismo anime. Esta especificación no añade otra vía de unión automática.
- **Constitución §4.5 y decisión «unificar sin duplicar»:** una sola definición de cada cosa; el agrupado, las reglas y la sincronización no pueden tener cada uno su criterio.
- **Constitución §3 y §5:** la compilación `assembleTv` y las pruebas verdes; auditoría independiente antes de publicar; descubrimientos en `docs/wiki/log.md`, abiertos en `pendientes.md`.
- **Reglas globales del usuario:** todo lo que toque datos del usuario lleva **copia previa verificada y validación expresa**; la restauración tiene validación propia; un paso no autorizado no se ejecuta. Hoy **restaurar una copia no está probado**.
- **Datos y comportamientos que deben seguir igual** (salvo lo que las preguntas abiertas de abajo decidan, p. ej. las 107 reglas sin ficha viva, que hoy ya no se aplican): favoritos (303), capítulos vistos (6765), progreso, estados («Mi lista»), portadas elegidas, series separadas a mano (323 reglas de separación y 14 uniones del usuario), «Series unidas» y «Repetidas» en Biblioteca, la sincronización de enlaces de AniList, la acción `SPLIT` y el resto de acciones de control por ADB, y los ficheros que ya hay en la NAS.
- **Interfaz D-pad** (constitución §1): nada de lo que ve el usuario cambia de forma ni de foco.
- **Alcance de verificación:** solo la Shield, con la sincronización, las descargas del repositorio y la copia a la carpeta de red apagadas; la BRAVIA y los ficheros de la NAS no se tocan hasta el final.

## How it proves it

- **Reproducción de regresión:** la prueba `ReproUnionesTest` (datos reales de las copias y de la NAS) mide cuántos identificadores de serie se mueven al aplicar los ficheros de la NAS tras un SPLIT; hoy da 8 en la BRAVIA y 8 en la Shield, y debe dar 0.
- **Origen de los ficheros de la NAS:** se usan sus copias ya guardadas en `backups/nas-despues-20261127/` (y las que se bajen después, solo lectura) y se entregan a la Shield como ficheros de importación; la NAS real no se modifica. `audit.py groups` ya existe (`tools/audit/wrong_groups.py`, documentado en `tools/README.md`).
- **Auditoría de grupos** (`audit.py groups`) sobre una **copia nueva** de la Shield tras migrar, tras tres reinicios y tras importar los ficheros antiguos de la NAS: 0 grupos sospechosos. La copia y el informe quedan en `backups/` con su fecha.
- **Pruebas unitarias** de las propiedades (importar dos veces = una; importar A luego B = B luego A; separar gana a unir; mismos datos ⇒ misma partición), con el resultado en la salida de `ship.js check`.
- **Comparación de antes y después** de las series de la copia real: la lista de todas las diferencias, revisada por el usuario; solo se esperan las uniones erróneas.
- **Cifras de datos del usuario** (`STATUS`) antes y después, y registro de `tools/tv.js health` sin `FATAL` ni `ANR`.
- Evidencia: informe de verificación con cada criterio, su medida y su resultado, en `docs/wiki/sdd/verifications/`.

## Behaviour

- Main path: el usuario separa una unión errónea (en pantalla o con `SPLIT`); la serie queda separada, la decisión viaja a los otros equipos al sincronizar y ningún equipo la vuelve a unir. Dos equipos con los mismos enlaces de AniList y las mismas decisiones muestran las mismas series.
- Edge cases:
  - Se importa el mismo fichero varias veces, o varios ficheros en cualquier orden: el resultado no cambia.
  - Un fichero de una versión anterior de Kaizen (por ejemplo los de la NAS de hoy) llega a un equipo con la versión nueva: no crea ni deshace ninguna unión. Qué se hace con las separaciones que trae queda en *Points to clarify*.
  - Dos decisiones del usuario sobre las mismas fichas: manda la más reciente; si empatan, manda separar. Una separación del usuario gana además a cualquier unión automática o venida de otro equipo.
  - Dos fichas distintas de una misma fuente no pueden compartir identidad; si pasara, se avisa en el registro y no se unen.
  - Una separación del usuario choca con un mismo anime de AniList en dos fichas: manda la separación.
  - Una regla del usuario nombra una serie que ya no tiene ninguna ficha viva: se conserva en un resumen del registro y no se aplica.
  - Un equipo nuevo sin datos: construye las series solo con los enlaces de AniList y las reglas que reciba, sin heredar uniones de ningún fichero antiguo.
- Error paths: si el cambio de datos de una serie falla a medias, la app arranca con los datos como estaban y lo dice en el registro; el usuario no ve cuelgues ni series desaparecidas. Un fichero ajeno o corrupto no puede unir nada ni borrar nada.

## Acceptance criteria

- Given la Shield con la separación del 27-nov aplicada y los ficheros antiguos de la NAS, When se importan en cualquier orden y se reinicia la app tres veces, Then `audit.py groups` da 0 grupos sospechosos y ninguna ficha cambia de serie respecto a la partición tras la migración.
- Given las copias reales del 28-nov, When se ejecuta la prueba de regresión con el código nuevo, Then ninguna serie se une ni se parte al aplicar los ficheros de la NAS (hoy se re-unen 8 series y 17 fichas pasan a un solo grupo).
- Given un conjunto de decisiones del usuario, When se aplican en el orden A,B y en el orden B,A, Then el resultado es idéntico; y When se aplican dos veces, Then es idéntico al de una.
- Given una separación del usuario y un fichero que trae una unión de esas mismas fichas (anterior o posterior), When se sincroniza o se importa, Then la serie sigue separada.
- Given dos equipos con los mismos enlaces de AniList y las mismas decisiones, When cada uno calcula sus series, Then la lista de series (qué fichas hay en cada una) es la misma.
- Given la Shield con 303 favoritos y 6765 capítulos vistos, When se migra, Then siguen 303 y 6765 (o las cifras actuales de ese momento), con su progreso y estados.
- Given una unión que el usuario hizo a mano, When se migra, Then sigue unida; y Given una separación del usuario, Then sigue separada.
- Given la migración, When se aplica, Then deja un informe (un fichero en `backups/` y su resumen en el registro, sin pantalla nueva) con **todas** las uniones que han desaparecido y las fichas de cada una. El usuario ha aceptado esa pérdida: el informe es trazabilidad, no una puerta.
- Given la Shield tras migrar, When se arranca y se reagrupa, Then no hay `FATAL EXCEPTION` ni `ANR` y el reagrupado de arranque registrado en `debug.log` no supera 68 s en la Shield (el doble del mayor tiempo medido hoy, 34 s).
- Given los seis enlaces de AniList que hoy se quitan en cada arranque (`chaumloschild`, `kimi-ni-maji-kyun`, `blackn-white-jammin-cats`, `227`, `ranma-2024`), When la Shield se reinicia dos veces con las entradas de datos apagadas, Then el registro no vuelve a decir «Enlaces que no se parecen a su ficha, quitados» en el segundo arranque.
- Given una acción `SPLIT` con una lista de grupos, When se aplica, Then los grupos quedan separados y siguen así tras sincronizar y reimportar.
- Given las mismas decisiones aplicadas con las llegadas en distinto orden y con retrasos distintos entre ellas (simulando una tele lenta y otra rápida), When se calculan las series, Then la partición es idéntica.
- Given la BRAVIA reinstalada desde cero con la versión nueva, When termina el catálogo y la pasada de AniList, Then `audit.py groups` da 0 sospechosos y, a igualdad de enlaces de AniList con la Shield, la lista de series (qué fichas hay en cada una) es la misma; las diferencias se explican por enlaces distintos.
- Given una copia previa verificada de la Shield, When se prepara la migración, Then el informe de verificación documenta el camino para volver atrás (qué se reinstala, qué se restaura, con su propia validación) y **la restauración de una copia se ha probado antes de migrar**, con una copia desechable y la validación del usuario, comprobando que favoritos, vistos y progreso coinciden.

## Points to clarify

- **suposición tomada** — Las separaciones que traen los ficheros de versiones anteriores (323 en el de la Shield, ~100 en el de la BRAVIA) se aprovechan cuando se pueden interpretar sin ambigüedad; las demás se registran y no se aplican. *Base:* una separación solo restringe, así que aprovecharla no puede volver a unir nada. *Riesgo:* una mala interpretación separaría de más una serie; el usuario lo corregiría uniéndola. Se confirma al aprobar.
- **suposición tomada** — Las 107 reglas del usuario que nombran series sin ninguna ficha viva hoy se guardan aparte, en un fichero de copia, y no se aplican. *Base:* hoy ya no se aplican y no hay datos que perder. *Riesgo:* si alguna ficha reaparece en el catálogo, su regla no actuaría hasta recuperarla del fichero. Se confirma al aprobar.
- **suposición tomada** — Las 31 portadas elegidas se conservan todas, asociadas a la ficha sobre la que se eligieron. *Base:* son decisiones del usuario y no hay motivo para descartarlas. *Riesgo:* una portada elegida para una serie que ahora se separa podría quedar en la parte equivocada; se vería al revisar el informe. Se confirma al aprobar.
- **suposición tomada** — La causa de fondo es que la identidad de una serie la reparte cada equipo por su cuenta, que lo que cruza entre equipos se traduce con pérdida y que el agrupado conserva memoria de lo ya unido. *Base:* la reproducción con el código y los ficheros reales (control sin importar: 0 movimientos; con ficheros de la NAS: 8, los mismos que registran las teles) y la lectura de `TitleRules.translateIds` y `SeriesResolver`. *Riesgo:* si hubiera otra vía de re-unión no reproducida (los seis enlaces que se quitan en cada arranque, por ejemplo), el criterio de 0 grupos sospechosos tras varios ciclos la detectaría.
- **suposición tomada** — Los ficheros de sincronización de versiones anteriores se **ignoran** (no se traducen ni se importan) en la versión nueva. *Base:* son justo lo que reintroduce las uniones; la BRAVIA se reinstala desde cero. *Riesgo:* si algún dato útil solo existiera en un fichero antiguo, no entraría; se mitiga conservando las copias de `backups/`.
- **suposición tomada** — La verificación se hace solo en la Shield aislada (sincronización, descargas y copia a la carpeta de red apagadas) y luego en la BRAVIA reinstalada, **no** entre las dos teles en caliente hasta que ambas cumplan los criterios. *Base:* petición del usuario del 28-nov. *Riesgo:* un fallo que solo aparezca al sincronizar las dos se vería en la última etapa.
- **suposición tomada** — La Shield es el equipo de referencia para regenerar el catálogo y los enlaces del repositorio `kaizen-sources`. *Base:* petición del usuario. *Riesgo:* si la Shield tuviera enlaces de AniList malos, se publicarían; se mitiga con la auditoría `groups` previa.
- **decisión diferida** — El comportamiento de la sincronización justo después de restaurar una copia: no cambia en este ciclo.
- **suposición tomada** — 68 s como umbral del reagrupado en la Shield (el doble del mayor valor medido hoy). *Base:* medidas del 27-nov (15,8 a 33,7 s en la Shield). *Riesgo:* si el diseño nuevo exigiera más, se discute con la medida delante.
- **decisión diferida** — Un enlace de AniList **incorrecto** que dos equipos aceptan por igual: se cubre con la auditoría y la revisión de enlaces, no con este cambio.
- **decisión diferida** — Mostrar al usuario un historial de uniones y separaciones: fuera de este ciclo.
- **área no formulable** — Cómo se comportará un tercer equipo que se una con datos de las dos teles ya migradas; se vuelve a mirar cuando la BRAVIA esté reinstalada.

## Revisions

- 2026-11-28 · Objeción y decisión: la reproducción mostró que **el camino que falla es uno concreto** (importar reglas ajenas) y que una mitigación de unas decenas de líneas lo cierra, frente a un cambio de diseño que toca reglas, agrupado, sincronización y migración de datos del usuario. El usuario eligió el cambio de fondo: la mitigación «solo mitiga» y quiere **eliminar la clase de fallo** (ids locales como origen del problema). La objeción queda registrada y no se vuelve a discutir; el riesgo de la migración se gestiona con copia previa, revisión de la lista de uniones que desaparecen y la verificación solo en la Shield.
- 2026-11-28 · `clarify` (respuestas del usuario): (1) las uniones antiguas sin respaldo **se aceptan como pérdida**, sin revisarlas una a una (queda un informe de trazabilidad); (2) entre decisiones del usuario **manda la más reciente**, con separar en caso de empate y separar siempre sobre lo automático; (3) la restauración de una copia **se prueba antes de migrar**; (4) la BRAVIA desde cero se prueba **con las dos variantes, primero sin repositorio**. Las tres preguntas restantes pasaron a suposiciones con recomendación, a confirmar en la aprobación.
- 2026-11-28 · Aprobada por el usuario, con la orden de no instalar nada hasta que avise (Shield y BRAVIA no se tocan; solo se trabaja en el repositorio y el PC).
