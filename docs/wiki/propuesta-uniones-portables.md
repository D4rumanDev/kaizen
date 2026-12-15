---
title: Propuesta - uniones de series portables (sin ids locales)
type: note
tags:
  - kaizen
  - propuesta
  - uniones
  - sincronizacion
updated: 2026-11-28
---

# Propuesta: uniones de series portables (sin ids locales)

Estado: **propuesta, sin aplicar**. Nada de esto está en el código ni en las teles. Los pasos para llevarla a cabo están en [plan-uniones-portables.md](plan-uniones-portables.md). Decisiones del usuario hasta ahora (28-nov): el id de ficha será un hash; se hará solo en la Shield, con las vías de entrada de datos apagadas; cuando se verifique, se actualizará `kaizen-sources` y se reinstalará la BRAVIA desde cero.

## 1. Problema

Las uniones erróneas (Dragon Ball Z + High School DxD + Shigatsu wa Kimi no Uso en un solo grupo de 17 fichas) **vuelven en horas** tras separarlas, en las dos teles. Medido el 28-nov a las 12:50 con `audit.py groups`: 6 grupos sospechosos de 313 en la Shield y 5 en la BRAVIA; anoche, tras el SPLIT, 0 y 0. Reproducido con el código real (`ReproUnionesTest`, ver `tools/README.md`):

| Caso | Ids movidos |
|---|---|
| BRAVIA tras el SPLIT, sin importar nada (control) | 0 |
| BRAVIA + fichero antiguo de la NAS | 8 (igual que su registro de las 22:32) |
| Shield + fichero de la BRAVIA de las 22:29 | 8, los mismos que hoy aparecen revertidos |

**Mecanismo.** Las reglas del usuario (`titles.json`: uniones, separaciones, portadas) se escriben con **ids de serie locales**. Para sincronizarlas, cada equipo añade un diccionario `fichas` (id → fichas) y el otro lo **traduce** (`UserTitles.import` → `TitleRules.translateIds`). Un id remoto cuyas fichas aquí son varias series se convierte en una unión de ids locales (`TitleRules.kt:126`), y `fillFrom` la suma sin mirar separaciones ni AniList. El filtro `JoinRules.safeGroups` solo cubre `groups`, no las reglas; `joinSharingKeys` no consulta `isSplit`; y el SPLIT por ADB (`detachGroup`) no anota ninguna separación.

## 2. Causa de fondo

No es un fallo puntual: son tres propiedades del diseño.

1. **Un id local no identifica nada fuera de su equipo.** Cada equipo reparte los suyos con un contador (`newSeries`). El 32 de la Shield no es el 5276 de la BRAVIA. Todo lo que cruza entre equipos hay que traducirlo, y la traducción **pierde información** (uno a varios).
2. **El agrupado tiene memoria.** La regla 3 de `SeriesResolver` («mismo id de serie: lo que ya se unió antes sigue unido») hace que el resultado dependa del historial, no solo de los datos actuales. Una unión vieja resucita desde cualquier fichero antiguo.
3. **Se sincroniza estado derivado.** Los `groups` y las reglas por id son consecuencia de otras cosas (enlaces de AniList + decisiones del usuario). Compartir la consecuencia en vez de la causa permite que dos equipos discrepen y que lo viejo gane.

Corregir solo la importación (mitigación, §3) cierra una puerta, pero mientras existan ids locales en el intercambio y memoria en el agrupado habrá otra. El tiempo, el procesador o la lentitud de una tele **no** intervienen: el resultado debe depender solo de los datos.

## 3. Mitigación (no es la solución)

Útil si hubiera que parar la hemorragia antes de acabar: `UserTitles.import` descarta una unión nueva que choque con una separación local o junte animes de AniList distintos; el SPLIT por ADB anota sus separaciones; `joinSharingKeys` respeta `isSplit`. Reduce la probabilidad, no elimina la clase de fallo. **No se aplica por separado**: la solución estructural la hace innecesaria (ver plan, etapa 2).

## 4. Solución estructural

Principio: **un id local nunca sale del equipo, la identidad de la ficha es la misma en todos y el resultado del agrupado es una función pura de datos compartidos.**

### 4.1 Id de ficha = hash

La ficha `fuente:slug` ya es la identidad global. Su id pasa a ser un hash de ella:

- **Entrada exacta:** `fuente` + `\u0000` + `slug original` (UTF-8, sin normalizar; el slug original es el que ya usa el libro de ids).
- **Función:** SHA-256 de la entrada; **los primeros 8 bytes** como entero de 64 bits en orden de red **con el bit de signo a 0** (63 bits, siempre `> 0`, porque el código exige `seriesId > 0`; ver `decisions.md`). Versión del algoritmo `1`, congelada: cambiar la normalización cambiaría todos los ids.
- **Representación:** `Long` en Room y en memoria; en JSON, 16 caracteres hexadecimales (un número JSON no representa 64 bits); en registros y pantallas, los 8 primeros.
- **Colisiones:** con 28 280 fichas la probabilidad es del orden de 2×10⁻¹¹. Aun así, al cargar el catálogo se comprueba que no haya dos fichas con el mismo id; si lo hubiera, se anota en el registro y **no se unen**.

Se elige SHA-256 truncado (viene en Java, no depende de bibliotecas, resultado especificado y estable) frente a hashes no criptográficos (más rápidos, pero un fichero ajeno podría fabricar una colisión). Calcular 28 000 hashes lleva milisegundos.

Consecuencias: la traducción de ids entre equipos desaparece (el diccionario `fichas`, `translateIds`), y no hace falta guardar un libro de ids de ficha.

### 4.2 Id de serie = el menor id de ficha de sus miembros

Dos equipos con la misma partición calculan el mismo id de serie, sin libro ni contador. Hoy, al unir series, ya manda el id menor (`SeriesIds.assign`), así que esto no añade inestabilidad nueva. Si cambia la pertenencia, cambia el id de serie; lo que dependa de él (progreso por serie, columnas derivadas de Room) se recalcula al cargar, como ya ocurre.

### 4.3 Reglas sobre fichas, con tiempo y lápida

Las reglas pasan a ser hechos entre fichas (por su id hash):

- `unir(a, b)`: el usuario dice que a y b son la misma serie.
- `separar(a, b)`: nunca van juntas.
- `portada(a, url)`: la portada de la serie de la ficha a.

Cada regla lleva **marca de tiempo** y **equipo**; quitar una regla deja una **lápida** (la misma idea que `Removals` ya usa para favoritos y vistos). Combinar dos conjuntos de reglas es conmutativo e idempotente: por cada par de fichas gana la regla más reciente. Un fichero antiguo no puede deshacer una separación posterior (su marca es anterior) e importar mil veces el mismo fichero da lo mismo (hoy infla `merges` hasta 1944 entradas). **Solo con ids hash esto no basta**: un fichero antiguo diría `unir [h(DBZ), h(DxD), h(Shigatsu)]` y se importaría tal cual; el tiempo y la lápida son lo que impide que lo viejo gane.

### 4.4 Agrupado sin memoria

`SeriesResolver.resolveSeries` deja de usar `idOf` para decidir grupos (se elimina la regla 3). Entradas: fichas del catálogo, enlaces aplicados de AniList (ya compartidos con fecha) y las reglas de §4.3. Orden fijo y determinista:

1. fichas de una misma fuente con la misma base de slug (`x` y `x-latino`), con las condiciones de años actuales;
2. mismo anime de AniList, con las condiciones actuales de años y forma;
3. `unir` del usuario;
4. `separar` del usuario como **restricción dura**, comprobada **al fundir grupos** (no solo al elegir destino): una separación gana siempre a cualquier unión, venga de donde venga.

Mismos datos en dos equipos ⇒ mismas series, sin importar el orden de llegada.

### 4.5 Qué se sincroniza y qué no

- **Sí:** reglas de §4.3 (con tiempo y lápida), enlaces de AniList (con lápida al quitarlos), favoritos, vistos, estados y progreso (ya por ficha).
- **No:** `groups`, el diccionario `fichas`, ni ningún id de serie. `groups` queda solo en la copia local de seguridad.
- Los ficheros de sincronización llevan una **versión de formato**. La app nueva **ignora las reglas y los grupos de ficheros de versión anterior** (no los traduce): así un fichero viejo de la NAS no puede reintroducir nada.

### 4.6 Enlaces de AniList

Hoy quitar un enlace «dudoso» no deja lápida: el otro equipo lo devuelve y se vuelve a quitar en cada arranque (las mismas seis series: `chaumloschild`, `kimi-ni-maji-kyun`, `blackn-white-jammin-cats`, `227`, `ranma-2024`, y `gintamadeg` en la BRAVIA). Se corrige igual: quitar = escribir una lápida con fecha; gana el más reciente.

## 5. Lo que ya favorece esta propuesta

Favoritos, vistos, estados y progreso **ya viajan por ficha** (`copy(seriesId = 0L)` al exportar, `KaizenProgress.exportPortable`, estados por `fuente`/`slug`). El cambio recae sobre las reglas, el agrupado y el id; no hay que reescribir los datos del usuario, solo recalcular sus ids derivados.

## 6. Qué se pierde y qué cuesta

- Las uniones hechas por versiones antiguas que hoy persisten por memoria y **no tienen respaldo** (ni enlace de AniList ni regla del usuario) desaparecen. Es lo buscado para las erróneas; las buenas se recuperan por AniList o con una regla. Se listan antes de aplicar (plan, criterio C3).
- Migración de `titles.json` (323 separaciones y 14 uniones reales; las 1944 infladas se descartan por repetidas): de pares de ids de serie a pares de fichas. Cada serie se representa por su ficha de menor id hash; la elección es estable.
- Es un cambio de diseño con pruebas, no un parche: se hace por ASDD.
- Los ids antiguos desaparecen: el libro de ids (`SeriesMap`, `SeriesRegistry`, su copia `series-ledger.json.gz`, `assign`, `moveSeries`, `followMoves`, `detach`, `restoreBackupIfEmpty`) deja de existir. Es menos código, pero la retirada es parte del riesgo.

## 7. Qué cierra del problema

| Fallo observado | Cómo queda cerrado |
|---|---|
| Un fichero de la NAS re-une series separadas | Se ignoran los ficheros de versión anterior; las reglas nuevas llevan tiempo y la lápida impide que lo viejo gane |
| Un id remoto con varias fichas aquí se vuelve una unión | No hay ids remotos: la regla nombra fichas |
| Una unión vieja persiste por la regla 3 | La regla 3 desaparece |
| El SPLIT por ADB no protege nada | Escribe `separar`, que es restricción dura |
| Las seis series «dudosas» se quitan en cada arranque | Los enlaces quitados llevan lápida |
| Dos equipos con los mismos datos discrepan | Función pura de los datos |

Queda sin cerrar: un enlace de AniList **incorrecto** que dos equipos acepten por igual (un error del emparejado, no de la sincronización). Eso lo cubre la auditoría `groups` y la revisión de enlaces, que siguen existiendo.
