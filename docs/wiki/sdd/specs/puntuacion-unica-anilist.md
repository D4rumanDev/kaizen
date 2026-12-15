---
type: spec
title: Spec — Puntuación única del parecido con AniList (empieza en 1 y solo resta)
description: QUÉ y POR QUÉ de que el parecido de una serie con su anime de AniList sea un solo número que empieza en 100 % y solo resta, sin pasar nunca de 100 % ni dar 100 % con pocos datos.
tags: [sdd, spec, anilist, puntuacion, dudas]
timestamp: 2026-12-01T13:00:00Z
topic: sdd
slug: puntuacion-unica-anilist
status: approved-in-autopilot
---

# Spec — Puntuación única del parecido con AniList

> Slug: `puntuacion-unica-anilist` · Status: **aprobada en autopilot, no punto por punto** · Creada: 2026-12-01 · El usuario pidió la idea («empiezas con un 1 y vas restando por cada cosa que no coincida»), eligió la opción (b) de la medición, respondió las cuatro preguntas de la especificación («1. recomendación si no duplica el trabajo; 2. que limiten; 3. mantener; 4. desglose») y pidió «llévalo hasta el final». Es una aprobación global por adelantado: la especificación se revisa después. Evidencia de partida: `sdd/verifications/escala-puntuacion-2026-12-01.md`.

## Problem & why

En «Dudas de AniList» el usuario ve «Parecido con todos los datos: 100 % (título 106 %)». Dos causas, medidas el 1-dic: el título del emparejador suma bonos de +0,03 por temporada, año y formato y no tiene tope; y el parecido total ignora los datos desconocidos, así que con solo el título conocido da 100 %. Hay dos escalas para lo mismo y ninguna dice con verdad «nada falla». El usuario no puede fiarse del número ni saber por qué una serie con 100 % aun así pregunta.

## Cost of not building it

El número seguirá confundiendo en cada revisión de dudas (hoy hay 631 pendientes) y el usuario seguirá teniendo que adivinar por qué pregunta una serie con 100 %. No hay pérdida de datos: es un coste de confianza y de tiempo en una pantalla que se usa a mano.

## The cheapest alternative

Limitar lo mostrado a 100 % y escribir por qué pregunta (la opción (c) de la medición). Cuesta casi nada, pero deja las dos escalas y un 100 % que sigue significando «lo poco que se sabe coincide»; el usuario eligió la escala única (b).

## Goals

- Un solo número, «parecido», que empieza en 100 % y solo resta por cada dato que no coincide.
- Nunca más de 100 %, y 100 % solo cuando nada de lo comparado falla y los datos principales (año y episodios) se pudieron comparar.
- La pantalla dice cuánto resta cada cosa y, si el máximo está limitado por datos que faltan, cuáles faltan.
- Una sola definición de la puntuación, en `AnilistCompare`, para que una fase posterior pueda aplicarla a los niveles del emparejado sin rehacerla.

## Non-goals / out of scope

- **No se toca el nivel del emparejado** (seguro, probable, dudoso, mal) ni `AnilistMatcher.VERSION` ni se repite el emparejado ni se cambian los enlaces guardados ni su puntuación guardada: es la fase posterior (b) de la medición.
- **No se cambian las condiciones de aceptación automática** (año y episodios iguales, ningún dato distinto, al menos tres coincidencias, título ≥ 70 %): solo se sustituye el «parecido total ≥ 90 %» por la nueva puntuación.
- **No se tocan los enlaces del usuario** (`origen = usuario`) ni nada en las teles.
- No se añade ningún dato nuevo a comparar, ni se cambia cómo se obtienen los de las webs.
- Sin botón nuevo, ajuste nuevo ni pantalla nueva.

## Users & context

El usuario, con el mando en la tele, revisando una serie dudosa («¿Es el mismo anime?»), y la resolución automática que corre sola al abrir la pantalla o con la acción `ANILIST_AUTO`.

## What the user can do

Ver, para cada serie dudosa, un parecido de 0 a 100 % que se explica solo: qué resta y por qué no llega a 100 %. Nada nuevo que pulsar; decidir sí o no como hasta ahora.

## What result they get

- «Parecido con todos los datos: N %» con N entre 0 y 100.
- «(título M %)» con M entre 0 y 100, sin bonos.
- Una segunda línea cuando haga falta: «Resta: año distinto −30 %, episodios distintos −30 %» y/o «Máximo 90 %: faltan año y episodios para comparar».
- Referencia aprobada: los ejemplos de *Acceptance criteria* (la salida esperada está escrita ahí, comprobable sin pantalla). Referencia visual: la pantalla actual, con una línea más de texto bajo la existente. *(Referencia escrita por el agente en autopilot; el usuario la confirma después: `review-after`.)*

## What it must respect

- Constitución §4.3: se decide por pruebas; un dato que falta no cuenta (no resta); uno fuerte que contradice resta más de lo que suma que coincida; el formato solo resta; la duración solo frena; los géneros pesan poco.
- Constitución §4.5: una sola definición, en `AnilistCompare`; no se duplica la comparación del emparejador.
- Constitución §4.6: medir antes y avisar con números; aquí se mide con una rejilla de casos y se anota qué decisiones cambian.
- Las 631 dudosas pendientes siguen siendo revisables; ningún enlace ya aplicado cambia.
- La resolución automática (`ANILIST_AUTO`, la pantalla) conserva ACCEPT/REJECT/ASK con las mismas condiciones salvo el umbral del total.
- Finales de línea CRLF/LF de cada fichero; barra invertida con las herramientas del proyecto.

## How it proves it

- Pruebas unitarias nuevas por cada criterio de aceptación (salida concreta del parecido, límite y desglose).
- Una rejilla de casos sintéticos (`ParecidoRejillaTest`) que compara la decisión de antes con la nueva (ACCEPT/REJECT/ASK), cuenta cuántas cambian y fija que ninguna aceptación de antes pasa a preguntar; queda en el informe de verificación.
- La medición sobre datos reales ya existe (`EscalaPuntuacionMedicionTest`) y no cambia: el emparejador (`AnilistMatcher.score`) no se modifica, y una prueba lo fija con los 190 casos conocidos.
- `:app:testDebugUnitTest` y `:app:assembleTv` en verde, `ship.js check` limpio.
- Evidencia: informe `sdd/verifications/puntuacion-unica-anilist-<fecha>.md`. **No se instala nada**: ver la pantalla en una tele queda como comprobación pendiente del usuario.

## Behaviour

- **Parecido:** parte de 100 %. Resta (a) lo que falta al título (100 % − parecido del título sin bonos, limitado a 0-100 %) y (b) una penalización por cada dato que difiere: fuertes (año, episodios, id de MyAnimeList) 30 % (id de MyAnimeList 40 %), formato 25 %, medios (estado, estudio) 10 %, duración 10 %, géneros 5 %. «Se parece» (CLOSE) resta la mitad. Lo desconocido y lo que coincide no restan. Nunca baja de 0 %.
- **Límite por datos que faltan:** 100 % menos 5 puntos por cada uno de año y episodios que no se pudo comparar (máximo 95 % si falta uno, 90 % si faltan los dos).
- **Título sin bonos:** el parecido de las palabras menos las penalizaciones del emparejador por temporada, año y formato del nombre, sin sus bonos, entre 0 y 100 %. El `AnilistMatcher.score` actual sigue igual para el nivel, los enlaces guardados y el descarte (< 0,1).
- **Resolución automática:** ACCEPT conserva sus condiciones y sustituye «total ≥ 0,9» por «parecido ≥ 65 %»; REJECT conserva «dos datos distintos» y sustituye «total < 0,4» por «parecido < 25 %» (con una tolerancia de 1e-9: justo en el 25 % se pregunta). Los umbrales salen de la rejilla (ver *Revisions*). Una aceptación con año o episodios sin comparar es imposible (ya lo exigía).
- **Sin título o sin ficha de AniList:** sin parecido, como hoy.
- **Desglose:** cada resta se lista con su etiqueta y su valor; el título solo aparece si resta algo.

## Acceptance criteria

1. Given un título sin bonos que coincide del todo, año y episodios iguales y ningún otro dato distinto, When se calcula el parecido, Then es exactamente 100 % y no hay restas ni límite.
2. Given el mismo caso con un título cuyo emparejador da 1,06 por bonos pero 0,97 sin ellos, When se calcula, Then el parecido es 97 % y «(título 97 %)», nunca 106 %.
3. Given solo el título conocido (año y episodios sin dato), When se calcula, Then el parecido no pasa de 90 % y el texto dice que faltan año y episodios.
4. Given un solo dato sin dato (año), When se calcula, Then no pasa de 95 %.
5. Given año distinto y episodios distintos con título perfecto, When se calcula, Then el parecido es 40 % y el desglose lista «año (distinto) −30 %» y «episodios (distinto) −30 %».
6. Given un dato que se parece pero no coincide (CLOSE), When se calcula, Then resta la mitad de lo que restaría si fuera distinto.
7. Given cualquier combinación de datos, When se calcula, Then el resultado está entre 0 % y 100 %, ambos incluidos.
8. Given una serie con año y episodios iguales, ningún dato distinto, al menos tres coincidencias, título ≥ 70 % (el del emparejador, con bonos) y parecido ≥ 65 %, When se resuelve sola, Then ACCEPT; con un dato distinto o sin año o episodios, ASK.
9. Given dos datos distintos y parecido < 25 %, When se resuelve sola, Then REJECT; con un solo dato distinto, o con año y episodios distintos pero un título de 85 % o más, ASK.
10. Given el emparejador, When se pide `AnilistMatcher.score` de un título con bonos, Then devuelve lo mismo que antes del cambio (los casos con 1,03, 1,06 y 1,09 siguen igual) y `VERSION` sigue en 3.
11. Given ninguna tele conectada, When se ejecutan `:app:testDebugUnitTest` y `:app:assembleTv`, Then terminan sin errores.

## Points to clarify

- **suposición tomada** — los pesos de las restas (30/40/25/10/10/5 %) y el límite de 5 puntos por dato principal que falta. *Base:* proporcionales a la fuerza de la prueba en la constitución §4.3 y calibrados para que ACCEPT y REJECT cambien poco (se mide con la rejilla). *Riesgo:* el usuario puede querer otros pesos; son constantes en un solo sitio.
- **suposición tomada (resuelta con la rejilla, ver *Revisions*)** — los umbrales de la resolución automática pasan de 90 %/40 % a 75 %/25 %.
- **suposición tomada** — el título «sin bonos» incluye las penalizaciones por temporada, año y formato *del nombre* y no se duplican con las de los datos de las webs. *Base:* son datos distintos (el nombre frente a la ficha). *Riesgo:* una leve doble resta en casos como «2nd Season» con año distinto.
- **decisión diferida** — aplicar la escala única a los niveles del emparejado (seguro/probable/dudoso), `VERSION` 4 y repetir el emparejado. Es la fase (b) de la medición; la puntuación quedará en un solo sitio para hacerlo sin rehacerla.
- **decisión diferida** — recalibrar con datos de las webs de las 631 dudosas reales (episodios, año, estado) para medir cuántas decisiones cambian en producción; requiere exportarlos de la tele.
- **área no formulable** — si el desglose debe verse también en la acción `ANILIST_AUTO` (solo cuenta, sin pantalla).

## Revisions

- **1-dic-2026 (implementación, autopilot):** los umbrales de la resolución automática pasan de 90 %/40 % a **65 %/25 %** (primero 75 %/25 %, corregido tras la auditoría). Motivo: con 90 % un caso documentado como clarísimo (Nisekoi: título 0,75 con año, episodios y tres datos más iguales) pasaba de aceptarse a preguntarse, porque en la escala nueva el título pesa entero y no entre muchos datos. Rejilla de 77 824 combinaciones: con 65 % se conservan las aceptaciones de antes salvo el 0,8 % (71 de 9 328 en una rejilla ampliada a seis datos más, que es lo que puede tener `compare`): títulos de 0,70 a 0,80 con bonos de +0,06 o más, o con el formato «parecido», pasan a preguntar (con 75 % se perdían más: el título del emparejador lleva bonos de hasta +0,09 que el parecido que se enseña no tiene, y el mínimo baja a 0,585; bajar el umbral a 0,58 lo evitaría pero aceptaría solas series que se enseñan con 58 %); 208 casos nuevos se aceptan; con 25 %, un título de 85 % o más con año y episodios distintos (un remake con el mismo nombre) se pregunta. **Coste que hay que vigilar:** la escala nueva descarta más que la de antes (descartaba 15 611 casos de la rejilla; ahora cambian 12 337 a descartar y 155 a preguntar), porque cada dato en contra resta. Descartar es «no se vuelve a preguntar»; por eso queda como `review-after` medirlo con datos reales de las webs. La rejilla enumera todas las combinaciones y no dice con qué frecuencia ocurren.
- **Redondeo y gramática (auditoría):** el parecido se redondea hacia abajo (99,6 % se escribe 99 %) y lo que resta hacia arriba (nunca «−0 %»), de modo que 100 % solo sale sin restas; «falta año» (singular) y «faltan episodios».
- **Desglose:** las etiquetas son «año (distinto)», «formato (parecido)», etc., sin género gramatical.
