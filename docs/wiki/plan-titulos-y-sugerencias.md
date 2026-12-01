---
title: Plan: títulos que se desplazan y sugerencias de búsqueda
type: plan
tags:
  - kaizen
  - plan
  - ui
updated: 2026-12-01
---

# Plan: títulos que se desplazan y sugerencias de búsqueda

**Estado a 1-dic-2026:** §1 (títulos que se desplazan) **hecho en la 6.3.2** (commit `56e8c77`; visto en la tableta, sin ver con mando en una tele). §2 (sugerencias en la búsqueda) **sin empezar**.

Decidido el 30-nov-2026 tras comparar la interfaz de Kaizen con la de SmartTube (por los nombres de sus clases; sin leer su código). **Aceptado:** títulos que se desplazan y sugerencias en la búsqueda. **Descartado por el usuario:** búsqueda por voz, hora de fin e imagen en imagen (no aporta si no se pueden leer los subtítulos). Estado (30-nov): **§1 implementado y publicado en la 6.3.2** (`CardMarquee.kt`, `CardText`, `LocalCardFocused` publicado por `FocusCard`; el diseño real difiere del descrito abajo, que era el inicial). Visto en la tableta con una tarjeta seleccionada con el dedo; **falta verlo en una tele con mando**. §2 sin empezar.

## 1. Títulos que se desplazan

**Qué:** con el foco quieto sobre una tarjeta, su título largo, hoy cortado con «…», se desplaza para leerse entero. Al mover el foco vuelve a cortarse.

**El panel de datos (lo que preocupaba).** Con el foco quieto `FocusInfoPanel` (`CardParts.kt`) sale tras `KaizenSettings.focusPanelDelay` segundos (1 a 5, por defecto 2) y se dibuja **sobre la portada** (`KaizenPosterCard.kt:267`), no sobre el título: no se tapan. El riesgo es de tiempo: dos cosas animándose a la vez y con ritmos distintos. Decisión: el desplazamiento empieza **a la vez que el panel**, con el mismo retardo (`focusPanelDelayMs()`), de modo que «foco quieto» significa una sola cosa y pasar por encima de las tarjetas mientras se navega no anima nada.

**Cómo:**
- `CardTexts` (`CardParts.kt:59`) recibe `focused: Boolean` (por defecto `false`). Con foco y texto que no cabe: `maxLines = 1`, sin elipsis, `Modifier.basicMarquee(initialDelayMillis = focusPanelDelayMs(), repeatDelayMillis = 1500, velocity = 40.dp)`. Sin foco, igual que ahora.
- Las tarjetas que lo usan: `KaizenPosterCard.kt:272` (`CardTexts(shown)`, ya tiene `focused`) y `KaizenEpisodeCard.kt:85` (título y línea de detalle). **Primer paso: listar todas** las tarjetas con título cortado (`grep "TextOverflow.Ellipsis"` en `tv/ui/components` y `tv/cards`) y decidir cuáles entran (probable: serie, capítulo y las anchas de «Seguir viendo»).
- **Movimiento reducido:** si las animaciones están desactivadas (`KaizenSettings.animationScale <= 0f`, Configuración › Pantalla › Animaciones) no hay desplazamiento y se queda la elipsis. Una función pura `marqueeActive(focused, animationScale, overflows)` decide, con prueba.
- **Tableta (sin foco):** al seleccionar una tarjeta con el dedo (primer toque, ver `TouchSelection.kt`) cuenta como foco y el título se desplaza; sin selección no hay movimiento.

**Comprobación:** pruebas de `marqueeActive`. El efecto en pantalla solo se ve en un equipo: en la Shield (mando, esperar el retardo con el foco quieto y capturar) y comprobar que la Bravia, el equipo más lento, no baja de fotogramas (`dumpsys gfxinfo` antes y después). Mover teclas por ADB en una tele pide el aviso del usuario.

**Riesgos:** `basicMarquee` puede seguir marcado como experimental en la versión de Compose del proyecto (se ve al compilar). El desplazamiento no debe cambiar el alto de la tarjeta (el título ya reserva `titleLines`).

## 2. Sugerencias en la búsqueda

**Qué:** en `SearchPage.kt` (hoy: campo de texto, 450 ms de espera y resultados por páginas; sin texto salen los géneros).
- **Sin texto:** fila «Búsquedas recientes» (las últimas 8, la más nueva primero). Pulsar una la escribe y busca. Una acción para quitar una (pulsación larga) y otra para borrar todas.
- **Con texto, mientras se escribe:** fila «Sugerencias» con hasta 6 títulos del catálogo propio que casan con lo escrito, antes de que lleguen los resultados. Pulsar una la escribe, busca y la guarda.

**Decisiones:**
- **Todo local.** Las sugerencias salen del catálogo ya guardado (`EntrySearch.byFoldedName(foldedEntries(), texto, limit)`, el mismo que usa `Catalog.tolerantCards`, sin tildes ni mayúsculas) y no se manda lo escrito a ningún servicio. El historial es una preferencia local (como `KaizenSettings.sortChoice`); no entra en la copia de seguridad ni en la sincronización.
- **Cuándo se guarda una búsqueda:** al pulsar «buscar» del teclado y al abrir un resultado con ese texto. Se recorta, se ignoran las de menos de 2 letras, no se repite (sin distinguir mayúsculas ni tildes: sube a la primera posición) y se queda en 8.
- **Ajuste:** «Guardar búsquedas recientes» (activo por defecto) y «Borrar historial» en Configuración. Apagarlo vacía el historial.
- **Foco con el mando:** hoy Abajo desde el campo va al primer género (`firstGenre`). Pasa a ir a la primera sugerencia o búsqueda reciente si hay, y si no a los géneros. El foco entre filas va por `focusGroup` como en `genreRows`.
- **Tableta:** las filas son tarjetas pulsables; hay que confirmar que `FocusCard` responde al dedo (si no, `touchClick`).

**Piezas (con prueba):**
- `SearchHistory` (lógica pura: añadir, quitar, vaciar, normalizar, tope, ida y vuelta del texto guardado). Prueba unitaria.
- `suggestionsFor(texto, títulos)` (puro: primero los que empiezan por el texto, luego los que lo tienen al inicio de una palabra, luego los que lo contienen; sin repetidos; tope 6; sin tildes ni mayúsculas). Prueba unitaria con títulos reales de ejemplo.
- La pantalla solo conecta las dos piezas con el campo.

**Comprobación:** pruebas unitarias; en la tableta (ya conectada por WiFi) captura de la pantalla con historial y con sugerencias y que el menú siga cerrado; con el mando en la Shield, el recorrido Abajo/Arriba entre campo, sugerencias, géneros y resultados.

**Riesgos:** la lista del catálogo en memoria (`foldedEntries()`) tiene unas 22 000 fichas: filtrar en cada pulsación debe ir en un hilo de fondo y con la misma espera de 450 ms (o menor, porque es local); medirlo en la Bravia. Si el catálogo aún no está cargado, no se muestran sugerencias (no se espera ni se pide nada).

## Orden y puertas

1. Títulos que se desplazan (cambio pequeño y visible) → pruebas → instalar en la tableta.
2. Sugerencias: piezas puras con pruebas → pantalla → tableta.
3. `ship.js check`, auditoría independiente y publicación con el flujo de siempre; versión 6.3.2 solo si el usuario pide release.
4. Nada se instala en las teles ni se publica sin la orden expresa del usuario.

## Fuera de alcance

Búsqueda por voz, hora de fin y imagen en imagen (descartados). Sugerencias desde AniList u otros servicios (mandarían lo escrito fuera). Temporizador de apagado (idea aparte, sin decidir).
