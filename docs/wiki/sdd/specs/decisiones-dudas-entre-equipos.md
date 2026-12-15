---
type: spec
title: Spec — Las decisiones sobre las dudas de AniList viajan entre equipos
description: QUÉ y POR QUÉ de que un «no son la misma serie» decidido en un equipo llegue a los demás, como ya llega el «sí», sin pisar lo decidido allí y sin perder nada.
tags: [sdd, spec, anilist, dudas, sincronizacion]
timestamp: 2026-12-15T10:45:00Z
topic: sdd
slug: decisiones-dudas-entre-equipos
status: approved
---

# Spec — Las decisiones sobre las dudas de AniList viajan entre equipos

> Slug: `decisiones-dudas-entre-equipos` · Status: **aprobada por el usuario el 15-dic-2026** · Creada: 2026-12-15 · El usuario preguntó si las dudas de AniList no deberían ser iguales en la Shield, la tele y la tableta, y pidió sincronizarlas. Tras la investigación (solo lectura) respondió «si» a empezar la especificación con tres recomendaciones como punto de partida (ver *Points to clarify*: aún no son decisiones confirmadas una a una).

## Problem & why

Cada equipo calcula sus propias dudas de AniList. Lo que el usuario decide en «Dudas de AniList» viaja a los demás **solo cuando dice «sí, es la misma serie»**. Cuando dice **«no, no es la misma»**, la decisión se queda en ese equipo y los otros siguen preguntando lo mismo. Hechos medidos en la Shield el 15-dic-2026: entre el 8 y el 15-dic los «sí» pasaron de 339 a 495 y los «no» de 30 a **193**; las dudas bajaron de 592 a 372. Esos 193 «no» son trabajo que el usuario tendría que repetir en cada equipo.

**Medido el 15-dic-2026 con copias de la Shield, de la tele (Sony BRAVIA) y de la tableta (Realme Pad).** Los estados (favoritos y vistos) sí coinciden: 310 favoritos y unos 6 950 vistos en los tres. Lo que no coincide son las decisiones sobre dudas:

- De los 193 «no» de la Shield, la tele los tiene así: **59 siguen como duda abierta**, **72 con un enlace automático aplicado** (la tele sigue usando justo el enlace que el usuario rechazó), 33 como descarte automático, 25 como el mismo «no» y **4 como un «sí» del usuario** (decisiones contrarias).
- Hay 502 dudas en la tele y 372 en la Shield; las 372 de la Shield están también en la tele, y 59 de las 130 que solo tiene la tele ya están decididas «no» en la Shield.
- El «sí» sí viaja: 405 de 405 «sí» comunes apuntan al mismo anime. Pero 88 «sí» de la Shield constan en la tele como enlaces automáticos (87 con el mismo anime): la tele los usa, pero no los trata como decisiones del usuario. **Causa (leída en el código, `AnilistShare.linksToTake`):** un enlace ajeno solo se toma si aquí no hay fila o si la fila es automática y no está aplicada; si el equipo ya había aplicado por su cuenta un enlace automático al mismo anime, el «sí» del usuario no se toma y su origen no cambia.
- **Tableta:** de los 200 «no» que hay entre los tres equipos (193 de la Shield, 30 de la tele y 10 de la tableta, con solapes), la tableta tiene **81 con un enlace automático aplicado, 54 como duda abierta, 25 como descarte automático, 25 que ni siquiera tiene en su catálogo** y 5 como un «sí» del usuario. En total hay 6 series con un «sí» en un equipo y un «no» en otro.
- Dudas abiertas hoy: 372 en la Shield, 502 en la tele y 303 en la tableta. Ya decididas «no» en otro equipo: 59 en la tele y 54 en la tableta (0 en la Shield, que es donde se decidieron casi todas).
- Los 4 pares contrarios son de fechas distintas (el «no» es el más antiguo), y los 4 «sí» de la tele tienen fechas casi iguales entre sí, a unos minutos unas de otras: parece la hora en que se recibieron, no la de la decisión (inferencia, sin comprobar en el código de la tele).

## Cost of not building it

Cada «no» se decide una vez por equipo. Y es peor que repetir trabajo: con los datos de arriba, en la tele **72 de los 193 «no» de la Shield siguen con un enlace aplicado que el usuario rechazó** y otros 59 siguen como duda. El usuario nunca llega a ver una lista de dudas que coincida entre equipos, y un enlace rechazado sigue mostrándose como bueno donde no se decidió. No hay pérdida de datos.

## The cheapest alternative

Decidir a mano en cada equipo (lo que se hace hoy), o restaurar la copia de estados de un equipo en otro: esa copia lleva favoritos, vistos y estados, pero **no** los enlaces con AniList. Ninguna de las dos quita el trabajo repetido; solo lo reparte.

## Goals

- Un «no, no es la misma» **nuevo** (con el anime rechazado) decidido en un equipo deja de preguntarse en los demás tras sincronizar. Los «no» antiguos se eliminan y se vuelven a verificar con las herramientas actuales en lugar de viajar.
- El «sí» sigue viajando como hasta ahora, sin cambios visibles.
- Si dos equipos deciden cosas distintas sobre la misma serie, todos terminan con la misma decisión: la más reciente.
- Un equipo con una versión anterior de la app sigue sincronizando sin perder ni romper nada.

## Non-goals / out of scope

- Las **dudas pendientes** no viajan: cada equipo sigue calculándolas con su catálogo.
- Los **descartes automáticos** del emparejado («parecido bajo») no viajan: se recalculan en cada equipo.
- No cambia el transporte de la sincronización (carpeta de red o servidor WebDAV) ni se crean ajustes nuevos.
- No cambia la pantalla de revisión más allá de que desaparezcan dudas ya decididas en otro equipo.
- **Fuera de alcance:** qué hacer si el usuario cambia de opinión sobre una serie que otro equipo ya agrupó con otra distinta, más allá de conservar sus datos (criterio 13). Si hace falta, será otra especificación.
- No se sincroniza nada más del usuario (ajustes, fuentes, favoritos, vistos): eso ya tiene su camino.

## Users & context

Una sola persona (Kaizen es de un solo perfil) con tres equipos: la Shield, una tele Android y una tableta, que sincronizan por la misma carpeta. Revisa dudas de vez en cuando, en el equipo que tiene a mano, y espera que lo decidido en uno valga en todos.

## What the user can do

Cualquier equipo con la sincronización activa y destino configurado puede decidir una duda («sí» o «no»). La decisión llega a los otros equipos en su siguiente sincronización, sin que el usuario haga nada más. El usuario también puede deshacer una decisión recién tomada.

## What result they get

Tras sincronizar, «Dudas de AniList» en otro equipo ya no lista las series decididas en el primero, y las muestra como decididas por el usuario, no como dudas ni como descartes automáticos. La referencia que aprueba el humano: el número de dudas que enseña la pantalla antes y después de sincronizar, y una captura de la tele; el valor esperado es «antes − las decididas en otro equipo».

## What it must respect

- **Lo decidido por el usuario no lo toca ningún trabajo automático** (`AnilistReview`: origen `usuario`).
- **Entre decisiones del usuario manda la más reciente** (decisión del 1-dic en `decisions.md`, para unir/separar; se extiende aquí). Para eso la fecha de una decisión debe ser la de cuando se tomó, no la de cuando llegó a otro equipo: hoy un enlace ajeno se guarda con la fecha de recepción, y con eso un «sí» antiguo recibido tarde ganaría a un «no» más nuevo.
- **Las lápidas reutilizan el mecanismo existente** de `Removals` (`decisions.md`: «no se crea un mecanismo nuevo»), con límites actuales por verificar: caducan a los 90 días y se indexan por ficha, no por ficha y anime. Requisito observable (decidido aquí): una decisión deshecha **sigue deshecha pasados 90 días** y mientras la ficha tarde en llegar; si las lápidas actuales no bastan, lo resuelve `plan`.
- **Aplicar una decisión recibida puede cambiar cómo se agrupan las series** (un «no» sobre un enlace automático que unía fichas las separa). Los favoritos, vistos y progreso de cada ficha deben seguirla sin perderse ni duplicarse (el mismo cuidado que ya tiene el agrupado al cambiar el id de una serie).
- **Los relojes de los equipos no son de fiar** (la tele ya tuvo la hora de abril por un servidor de hora desfasado; el 8-dic se corrigió un fallo de «hora futura» en los ajustes sincronizados). Una decisión con fecha en el futuro no debe ganar para siempre a las posteriores hechas en otro equipo.
- **Una versión anterior de la app puede reescribir lo compartido** sin saber de las decisiones nuevas; eso no debe hacerlas desaparecer.
- **El «sí» sigue viajando y aplicándose igual** (mismos enlaces, mismo anime). Lo único que cambia, a propósito (decisión del usuario, 15-dic), es que una decisión del usuario recibida **pasa a constar como decisión del usuario** también donde ya había un enlace automático al mismo anime (hoy no ocurre: es la causa de los 88): el emparejado automático ya no lo toca, ni siquiera al subir la versión del emparejado.
- **Una versión anterior de la app** que lea el fichero compartido no debe fallar ni descartar lo que sí entiende.
- **Constitución:** copia verificada antes de tocar datos de la TV, instalación con `-f`, base de datos fuera del hilo principal, pruebas unitarias en verde antes de cerrar.
- **Nada de datos propios en el repositorio** (IPs, usuario, claves).

## How it proves it

Una prueba de convergencia por cada criterio de aceptación, con dos o tres equipos simulados y una carpeta compartida simulada (sin red), en el estilo de las pruebas de `Removals` y `AnilistShare`. Después, en la TV real: copia previa de cada equipo, sincronizar y comparar con `audit.py pending` las dudas antes y después. Antes de aplicar nada en un equipo real, un recuento sin aplicar de lo que cambiaría, y la copia previa de ese equipo como vuelta atrás (restaurarla devuelve lo anterior; se prueba antes en una copia desechable, como en las uniones portables). La evidencia (salida de las pruebas, recuentos y captura) queda en `docs/wiki/sdd/verifications/decisiones-dudas-entre-equipos-<fecha>.md`.

## Behaviour

- **Un «no» rechaza un anime concreto** para esa ficha: otro anime distinto que se proponga después se pregunta de nuevo, y una ficha puede acumular varios «no» (uno por anime rechazado). Un conflicto entre «sí» y «no» se resuelve por ficha y anime: un «no» a X no choca con un «sí» a Y.
- **Principal:** el equipo A guarda un «no» → sincroniza → el equipo B lo recibe en su siguiente sincronización → la duda desaparece de B y queda como decidida por el usuario.
- **Conflicto:** A dice «no» y B dice «sí» (o al revés) sobre la misma serie → tras sincronizar los dos tienen la decisión de fecha más reciente.
- **Deshacer:** A deshace su decisión → B vuelve a tener la duda, salvo que B haya decidido algo más reciente.
- **Equipo que no conoce la serie** (aún no tiene la ficha) → la decisión no se pierde y se aplica cuando la ficha llegue.
- **Sin destino de sincronización:** nada cambia.
- **Error de lectura o escritura de la carpeta compartida:** la sincronización de estados sigue como hoy; lo de las dudas se reintenta en la siguiente.
- **Repetir la sincronización** sin cambios no cambia nada.
- **Lo ya decidido antes de esta versión: los «sí» sí viajan; los «no» antiguos no viajan, se eliminan** (no guardan qué anime rechazaron; criterio 20) y sus fichas pasan por duda. La primera sincronización puede cambiar muchas series a la vez en un equipo (cuántas lo dirá el recuento previo), así que antes de aplicar se puede ver cuántas cambiarían, sin aplicarlas.

## Acceptance criteria

1. Given dos equipos con la misma duda abierta, When el usuario decide «no» en A y ambos sincronizan, Then B ya no muestra esa duda y la serie consta como decidida «no» por el usuario.
2. Given la misma situación con «sí» y una ficha sin fila previa en B, When ambos sincronizan, Then B tiene aplicado el mismo enlace al mismo anime que hoy y consta como decisión del usuario (el emparejado automático no lo cambia).
3. Given A decide «no» al anime X el lunes y B decide «sí» a ese mismo anime X para la misma ficha el martes, When ambos sincronizan, Then los dos quedan con «sí».
4. Given A decide «no» y B decide «sí» en el mismo instante, When sincronizan, Then los dos quedan con «no».
5. Given A deshace una decisión que B ya había recibido y B no ha decidido nada después, When sincronizan, Then B vuelve a tener la duda.
6. Given B decidió algo más reciente que el deshacer de A, When sincronizan, Then B conserva su decisión.
7. Given un descarte automático («parecido bajo») en A, When sincronizan, Then B no lo recibe.
8. Given una duda pendiente sin decidir en A, When sincronizan, Then B no recibe nada de ella.
9. Given B con una versión anterior de la app, When sincroniza con una carpeta que lleva decisiones nuevas, Then sigue sincronizando favoritos, vistos y enlaces «sí» sin error y no pierde nada.
10. Given una carpeta ya sincronizada, When se sincroniza otra vez sin cambios, Then no se escribe ni cambia ningún dato local.
11. Given A con un «no» sobre una serie que B no tiene en su catálogo, When B sincroniza y más tarde recibe la ficha, Then la serie aparece ya decidida y no como duda.
12. Given cualquier sincronización, When termina, Then ningún enlace «sí» ni decisión del usuario existente ha desaparecido salvo por una decisión más reciente, un deshacer, la eliminación de los «no» antiguos (criterio 20) o la vuelta a duda de un par contrario sin fecha fiable (criterio 16).
13. Given una decisión recibida (un «no», un «sí» o un deshacer) que cambia cómo se agrupan las fichas de una serie, When se aplica, Then los favoritos, vistos y progreso de cada una de esas fichas siguen ahí (el mismo recuento por ficha antes y después, sin duplicados) y se ven en la serie en la que la ficha queda.
14. Given una decisión recibida con fecha posterior a la hora actual del equipo que la recibe, When se aplica, Then se trata como tomada en el momento de recibirla, fijado una sola vez (nunca más tarde que su reloj) y cualquier decisión tomada después, en cualquier equipo, la sustituye. Al reenviarla se conserva su fecha original (nunca se re-estampa), de modo que sincronizar de ida y vuelta no cambia nada (criterio 10).
    - Límite aceptado: un equipo con el reloj **atrasado** puede perder ante una decisión anterior hecha con el reloj bien; no se corrige (no hay forma de saber la hora real de otro equipo).
15. Given una versión anterior de la app que reescribe lo compartido sin conocer las decisiones nuevas, When los equipos nuevos sincronizan después, Then ninguna decisión se ha perdido.
16. Given «sí» tomados antes de actualizar la app, When se sincroniza por primera vez con la versión nueva, Then llegan a los demás y se aplican como en el criterio 1; las que no tienen una fecha de decisión fiable (las recibidas de una versión anterior de la app y las de fecha 0) cuentan como las más antiguas, y si dos decisiones contrarias sobre la misma ficha y el mismo anime no tienen fecha fiable, la ficha vuelve a ser una duda para que el usuario decida (no se pisa ninguna).
17. Given dos «sí» del usuario sobre la misma ficha con animes distintos, When ambos equipos sincronizan, Then los dos quedan con el de fecha más reciente.
18. Given un equipo con decisiones recibidas por aplicar, When se pide el recuento previo, Then se informa de cuántas series cambiarían y no se cambia ningún dato.
    - Y no se aplica nada hasta que exista una copia verificada de ese equipo.
    - Y si la aplicación se interrumpe a medias, al repetirla se completa sin duplicar ni perder nada.
19. Given un «no» sobre el anime X para una ficha, When el emparejado (en cualquier equipo) propone después el anime Y distinto de X para esa ficha, Then Y se muestra como una duda nueva y no se aplica solo; y si propone X otra vez, no se vuelve a preguntar.
20. Given un «no» antiguo (sin anime rechazado guardado), When se ejecuta la limpieza con la versión nueva en un equipo, Then:
    - se elimina de ese equipo solo si existe antes una copia verificada de él y el recuento previo;
    - no se envía a otros equipos;
    - su ficha, en ese equipo y tras cualquier pasada del emparejado, no queda con un enlace aplicado por el emparejado hasta que el usuario decida (si hay un candidato aparece en la lista de dudas; si no lo hay, queda sin enlace y sin duda; el nuevo «no» ya guarda el anime rechazado);
    - los «sí» y los enlaces automáticos de otras fichas y de otros equipos no se tocan (los 72 de la tele y 81 de la tableta se quedan);
    - la copia previa permite recuperar las filas eliminadas.
21. Given un «no» al anime X y otro «no» al anime Y para la misma ficha, When se sincroniza, Then los dos se recuerdan en todos los equipos y ni X ni Y se vuelven a preguntar; un tercer anime Z sí se pregunta.
22. Given un «sí» del usuario en A sobre una ficha en la que B ya tenía aplicado un enlace automático al mismo anime, When sincronizan, Then en B la ficha consta como decisión del usuario (el emparejado no la toca) y el enlace no cambia; y si el automático de B apunta a otro anime, B queda con el del usuario.
23. Given dos equipos que sincronizan a la vez, cada uno con una decisión distinta sobre fichas distintas, When ambos terminan y sincronizan una vez más, Then los dos conservan las dos decisiones.
24. Given un equipo con una versión anterior que vuelve a crear un «no» antiguo después de eliminarlos, When sincroniza con los equipos nuevos, Then ese «no» no se envía a otros equipos y solo se elimina de nuevo con la confirmación expresa del usuario.
25. Given una decisión sobre una ficha que el equipo receptor aún no tiene, When pasan semanas sin que la ficha llegue, Then la decisión sigue guardada y se aplica cuando la ficha llegue.
27. Given dos «no» sobre la misma ficha (anime X y anime Y) y un deshacer del «no» a X en A, When sincronizan, Then B conserva el «no» a Y y solo recupera la duda de X; y si el deshacer y una decisión sobre X tienen la misma fecha, gana el deshacer.
28. Given una decisión deshecha en A, When pasan más de 90 días y sincroniza un equipo que aún la tenía, Then la decisión no reaparece.
26. Given la actualización a la versión nueva en un equipo con decisiones guardadas, When arranca, Then todas las decisiones, «no» y «sí», siguen ahí (la base de datos se migra sin perder datos).

## Points to clarify

- **suposición tomada** (confirmada por el usuario el 15-dic: «punto 5 según propuesta») — solo viajan las **decisiones del usuario** («sí» y «no»); las dudas pendientes y los descartes automáticos no. *Base:* las dudas dependen del catálogo y de la versión del emparejado de cada equipo. *Riesgo:* si el usuario quiere que las dudas pendientes también coincidan, cambia el alcance y la prueba de convergencia.
- **suposición tomada** (confirmada por el usuario el 15-dic: «punto 5 según propuesta») — gana siempre la decisión más reciente entre dos del usuario. *Base:* `decisions.md` (1-dic: «manda la más reciente»). *Riesgo:* hoy «lo del usuario nunca se pisa» (`AnilistShare`); cambiarlo es un cambio de comportamiento visible. Hay 4 pares contrarios reales entre la Shield y la tele.
- **decisión tomada** (usuario, 15-dic: «punto 2 según propuesta») — en un empate exacto de fecha entre «sí» y «no» gana «no», igual que «separar» gana a «unir» en `decisions.md`.
- **decisión tomada** (usuario, 15-dic) — deshacer una decisión viaja, con el mismo mecanismo de lápidas que los enlaces quitados (`Removals`).
- **decisión tomada** (usuario, 15-dic) — la decisión vale **por ficha**, que es como se guarda hoy cada fila, porque cada equipo agrupa las series a su manera.
- **decisión tomada** (usuario, 15-dic) — una decisión recibida de otro equipo **consta como decisión del usuario** en el equipo que la recibe, **incluso si ese equipo ya tenía aplicado un enlace automático al mismo anime** (los 88 «sí» de la Shield que en la tele constan como automáticos dejan de ser un caso). Si el enlace automático local apunta a un anime distinto, manda la decisión del usuario.
- **suposición tomada** — «deshacer» es el que ya existe en la pantalla de revisión (la última decisión tomada en ese equipo); no se amplía. Si A deshace y luego vuelve a decidir, vale la regla de siempre: la más reciente. *Base:* `AnilistReview.undo` restaura la fila anterior de la ficha. *Riesgo:* no se podrá deshacer desde otro equipo una decisión recibida; para corregirla hay que decidir otra vez.
- **suposición tomada** — la identidad de una ficha es la misma en todos los equipos (fuente y slug). *Base:* el identificador de ficha se calcula igual en todos (`FichaId`). *Riesgo:* si una web cambia el slug de una serie, la decisión queda huérfana (fuera de alcance).
- **decisión diferida** — marcar en la pantalla de revisión que una decisión viene de otro equipo.
- **decisión diferida** — una vista para revisar o corregir en bloque lo decidido en otros equipos.
- **decisión tomada** (usuario, 15-dic: «descartado, porque si propone un anime distinto, puede que sea correcto») — un «no» rechaza **el anime concreto propuesto para esa ficha**, no deja la ficha sin anime para siempre. Si después se propone un anime **distinto**, vuelve a ser una duda (nunca se aplica solo sobre un «no»). Esto **cambia a propósito el comportamiento actual**: hoy un «no» deja la ficha sin enlace y nada vuelve a proponerle otro; hace falta además guardar qué anime se rechazó.
- **decisión tomada** (usuario, 15-dic: «descartar significa que pueden haber errores en esas no uniones y que es mejor eliminar los 193 descartes, 30 y 10») — los «no» antiguos del usuario (los que no guardan qué anime rechazaste: 0 de 193) **se eliminan** en cada equipo (193 en la Shield, 30 en la tele, 10 en la tableta), porque pueden contener errores. Sus fichas se vuelven a evaluar con las herramientas de revisión actuales y, si procede, salen como duda para decidir otra vez. Solo los «no» nuevos (con el anime rechazado) viajan. Los «sí» antiguos y **los enlaces automáticos se mantienen** («los que están hechos automáticos valen»). Eliminar datos del usuario exige copia verificada previa de cada equipo y recuento antes de eliminar.
- **decisión tomada** (usuario, 15-dic: «B», en `clarify`) — tras eliminar un «no» antiguo, su ficha **pasa siempre por duda** en ese equipo: el emparejado no aplica nada solo hasta que el usuario decida. No toca los enlaces automáticos ya existentes en otros equipos.
- **suposición tomada** — una fecha de decisión es **fiable** solo si la grabó una versión nueva de la app en el momento de decidir; las recibidas de versiones anteriores y las de fecha 0 no lo son. *Base:* hoy un enlace ajeno se guarda con la fecha de recepción (`AnilistShare`). *Riesgo:* si una fecha vieja era buena, se trata como antigua y pierde ante una decisión nueva.
- **suposición tomada** — las decisiones nuevas **no viajan en un sitio que una versión anterior reescriba o descarte** (el fichero actual solo lo entiende la versión 1 y solo guarda enlaces aplicados). *Base:* criterios 9 y 15. *Riesgo:* cómo se logra lo decide `plan`; si no se puede sin riesgo, se acota el alcance.
- **suposición tomada** — varios «no» por ficha exigen cambiar lo que se guarda en la base local; esa migración conserva todos los datos (criterio 26). *Base:* hoy hay una fila por ficha.
- **suposición tomada** — una decisión sobre una ficha ausente se guarda sin caducidad. *Base:* son pocas y pesan poco. *Riesgo:* si la ficha nunca llega, queda guardada sin uso.
- **suposición tomada** — dos equipos que escriben a la vez pueden pisarse en una pasada, pero la siguiente sincronización converge (criterio 23). *Base:* hoy el fichero compartido se reescribe entero sin bloqueo entre equipos. *Riesgo:* una decisión puede tardar una sincronización más en llegar.
- **suposición tomada** — la eliminación de los «no» antiguos es **única por equipo** y solo corre con la confirmación expresa del usuario en ese momento, tras copia verificada y recuento (criterios 18 y 20). *Base:* eliminar datos del usuario es acción de riesgo. *Riesgo:* si el usuario quiere que corra sola al actualizar, cambia el criterio 20.
- **decisión tomada** (usuario, 15-dic) — los enlaces automáticos aplicados sobre fichas que tenían un «no» antiguo (72 en la tele, 81 en la tableta) **se quedan**: valen.
- **decisión tomada** (usuario, 15-dic: «si») — «una serie puede tener más de un descarte y más de una unión». Lectura confirmada: una **ficha** puede acumular **varios «no»** (cada uno sobre un anime distinto) y se recuerdan todos; una **serie** (varias fichas) tiene un enlace por ficha, y varias uniones entre fichas como ya permite el agrupado; **una ficha enlaza con un solo anime**, como hoy. Si algún día una ficha tuviera que enlazar con más de un anime, sería otra especificación.
- **decisión tomada** (usuario, 15-dic: «que vuelvan a ser duda») — los pares contrarios con fecha no fiable (hoy 4 entre la Shield y la tele, 6 en los tres equipos) vuelven a ser una duda para que el usuario decida otra vez, en vez de que gane una fecha de recepción falsa.

## Objeción registrada (no bloquea)

Antes de redactar busqué el argumento más fuerte contra construirlo: que el coste fuese una inferencia, porque solo había copia de la Shield. **Se midió el mismo día con la tele y el coste existe y es mayor de lo supuesto** (ver *Problem & why*: 72 enlaces rechazados que siguen aplicados y 59 dudas repetidas). La objeción queda resuelta para la tele. La tableta, medida después, confirma lo mismo y más (81 enlaces rechazados aún aplicados, y 25 fichas que no tiene en el catálogo). No cambia la decisión de construir.

## Revisions

- 2026-12-15 — primera versión (borrador). Sin aprobación del usuario todavía.
- 2026-12-15 — el usuario aclara «descartar»: se **eliminan** los «no» antiguos (193, 30 y 10) por si tienen errores; los enlaces automáticos valen; una ficha puede tener varios «no» y una serie varias uniones (criterio 21 y una pregunta abierta sobre ese alcance). Sustituye a la interpretación anterior («dejan de contar»).
- 2026-12-15 — decisiones del usuario: un «no» rechaza el anime concreto (cambia el comportamiento actual; criterio 19 y una pregunta nueva sobre los 193 «no» antiguos, que no guardan el anime rechazado) y los pares contrarios con fecha no fiable vuelven a ser duda. Queda una pregunta abierta.
- 2026-12-15 — revisión independiente de ojos nuevos: fechas heredadas no fiables (criterio 16 y pregunta abierta), significado de un «no» (pregunta abierta), criterio de recuento previo y copia (18), coherencia del «sí» con su origen (criterio 2 y «Lo que debe respetar»), criterio 13 generalizado a cualquier decisión que reagrupe, criterio 14 concretado con su límite aceptado, empate unificado (criterio 4), alcance de deshacer y suposición sobre la identidad de la ficha. Dos preguntas esperan decisión del usuario.
- 2026-12-15 — el usuario confirma («si») que una ficha enlaza con un solo anime y puede acumular varios «no», y reafirma que los «no» antiguos (descartes antiguos) **se eliminan**. Autoriza el commit del documento («apruebo commits»); el borrado real en cada equipo sigue necesitando su validación expresa en el momento. Sin preguntas abiertas.
- 2026-12-15 — `clarify`: pregunta única «¿qué pasa con la ficha tras eliminar su «no» antiguo?» → **B, siempre por duda** (criterio 20 y comportamiento corregidos). Porque con la otra opción el emparejado podría volver a aplicar solo el anime que el usuario rechazó (72 y 81 casos medidos en tele y tableta). Suposición registrada: eliminación única, por equipo y con confirmación.
- 2026-12-15 — auditoría independiente (NO APROBADO, 3 bloqueantes): corregidos B1 (criterio 12 con sus excepciones), B2 (criterio 20 observable) y la nota sobre lápidas. **B3 resuelto:** el origen sí viaja, pero `linksToTake` no toma el «sí» si ya hay un enlace automático aplicado; es la causa de los 88 (criterio 22 nuevo). También pendientes: «fecha fiable» (16), reenvío de fechas (14), versión del fichero compartido y varios «no» por ficha (esquema nuevo).
- 2026-12-15 — `clarify` cierra los huecos de la auditoría sin preguntar (sin decisión nueva del usuario): fecha fiable definida, fechas no re-estampadas, decisiones nuevas sin romper versiones anteriores, migración, escrituras simultáneas, ficha ausente sin caducidad, criterio 18 dividido y criterios 23 a 26. Todo queda como suposición vetable.
- 2026-12-15 — segunda revisión independiente (APROBABLE CON RESERVAS): corregidas la contradicción del criterio 20 (ahora por equipo y por puntos), el área no formulable (pasa a fuera de alcance), la granularidad por anime del 16, el empate deshacer/decisión y los 90 días (criterios 27 y 28), la fecha de recepción fijada una vez y los criterios 2 y 13.
- 2026-12-15 — **aprobada** por el usuario («si») sobre el texto de 28 criterios, tras dos revisiones independientes. La eliminación real de datos en cada equipo sigue necesitando su validación expresa en ese momento.
- 2026-12-15 — revisión propia antes de aprobar: añadidos los efectos sobre favoritos y vistos al cambiar la agrupación, los relojes desfasados, las versiones anteriores que reescriben lo compartido, la primera sincronización masiva y el recuento previo sin aplicar (criterios 13 a 17). La aprobación condicional del usuario («si no hay nada que pueda producir un error») queda pendiente de que confirme el documento revisado.
- 2026-12-15 — medida también con la tableta; confirmados por el usuario deshacer viaja, decisión por ficha y la decisión recibida conserva su origen. Falta su aprobación expresa de la especificación.
- 2026-12-15 — medida con la tele (copias del mismo día); confirmados por el usuario el empate (gana «no») y las dos suposiciones de base; añadidas dos preguntas (origen de la decisión recibida; tableta sin medir) y el hallazgo de la fecha de recepción.
