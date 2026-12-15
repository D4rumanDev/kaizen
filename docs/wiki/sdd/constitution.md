---
title: Constitución de ingeniería
type: constitution
tags:
  - rules
  - quality-bar
  - android-tv
  - sdd
updated: 2026-11-19
---

# Constitución y Estándares No Negociables de Kaizen

Este documento define los principios arquitectónicos, directrices de seguridad y estándares de ingeniería que rigen el desarrollo de Kaizen. Cualquier cambio propuesto por un agente o desarrollador debe cumplir obligatoriamente estos requisitos.

---

## 1. Principios de Plataforma (Android TV)

1. **Navegación 100% Operable por D-Pad / Mando**:
   - Cada botón, tarjeta, menú y diálogo debe tener estados de foco visuales nítidos (`state_focused`) y ser alcanzable sin pantalla táctil ni ratón.
   - En Compose o vistas tradicionales, nunca dejar elementos interactivos huérfanos de foco ni atrapar el foco en bucles infinitos.
2. **Prevención de ANR por Almacenamiento Lento**:
   - Al desplegar por ADB, debe usarse siempre el modificador `-f` (`adb install -r -f`) para forzar la instalación en la memoria interna del dispositivo.
   - La instalación en volúmenes ampliados o unidades USB lentas degrada la I/O unas 2.5 veces y produce ANRs durante el arranque o la sincronización masiva de datos.
3. **Liberación de Pantalla en Pausa**:
   - Si el reproductor entra en pausa, a los 10 minutos debe soltar el wakelock / cerrar la pantalla para permitir la activación del protector de pantalla de Android TV.

---

## 2. Red y Fuentes de Datos (Scrapers)

1. **Protocolo Anti-Bloqueo y Bypass de Cloudflare**:
   - Respetar las pausas y tiempos de espera configurados en `Bypass.kt` y `BypassUtil.kt`.
   - No realizar ráfagas paralelas descontroladas contra las fuentes (`animeav1`, `animegratis`, `jkanime`) para evitar bloqueos permanentes de IP o captchas recurrentes.
2. **Ciclo de Recorrido del Catálogo**:
   - La sincronización completa del catálogo se ejecuta periódicamente (cada 14 días) y une duplicados mediante normalización de títulos y metadatos ponderados.
   - Las operaciones de base de datos (`CatalogDB`, `UserDB`) deben realizarse siempre fuera del hilo principal (`Dispatchers.IO`).

---

## 3. Calidad de Código y Depuración del APK

1. **Flujo de Compilación Obligatorio**:
   - La variante de compilación primaria es `tv` (`./gradlew :app:assembleTv`).
   - El keystore de producción/despliegue es `kaizen-tvlibre.jks` con alias `origami` y contraseña leída desde `kaizen-tvlibre.pass`.
2. **Piso de Pruebas**:
   - Antes de cerrar cualquier tarea, se deben ejecutar y pasar las pruebas unitarias:

     ```bash
     ./gradlew :app:testDebugUnitTest
     ```

3. **Protocolo de Depuración de Crashes**:
   - Al diagnosticar cuelgues o bloqueos del APK:
     1. Limpiar el logcat: `adb shell logcat -c`
     2. Forzar detención: `adb shell am force-stop app.kaizen`
     3. Lanzar mediante intent Leanback:

        ```bash
        adb shell monkey -p app.kaizen -c android.intent.category.LEANBACK_LAUNCHER 1
        ```

     4. Comprobar PID y excepciones fatales:

        ```bash
        adb shell "logcat -d | grep -E '(FATAL EXCEPTION|ANR in app.kaizen)'"
        ```

4. **Protección de Secretos y Configuración Local**:
   - Ficheros como `local.properties`, keystores (`*.jks`, `*.pass`) y direcciones IP privadas de red local jamás deben incluirse en commits.

---

## 4. Datos y Emparejado con AniList

Decisiones del usuario que no se repiten en cada sesión. El detalle vive en `docs/wiki/emparejado-anilist.md` y `docs/wiki/webficha-esquema.md`.

1. **`WebFicha` se mantiene limpia**:
   - Guarda solo lo que dijo la web, nunca rellenada con datos de AniList.
   - Lo que se ve sale de `FichaResuelta`: AniList primero y la web, campo a campo, para lo que falte.
2. **La unión es siempre contra AniList, por id**:
   - Dos fichas de fuentes distintas se unen solo porque ambas enlazan al mismo anime.
   - El «plan B» de «Unidas solas» (`JoinedCheck.cohesion`) es intencionado: aprende de las uniones ya hechas para identificar las que faltan y después une por el id de AniList, nunca a la ficha de otra fuente.
3. **Se decide por pruebas, no por el nombre**:
   - Fuertes: `idMal`, fecha de inicio, episodios, formato, duración, relaciones y capítulos que lista la fuente. Medios: estudio, país, origen, temporada. Débiles: géneros y sinopsis.
   - Un dato que falta no cuenta (una web que no da la duración la deja vacía). Uno fuerte que contradice resta más de lo que suma que coincida.
   - El formato solo resta. La duración solo se compara en fichas de un episodio y, en la resolución automática, solo puede frenar: nunca completa las coincidencias necesarias. El id del tráiler es flojo: solo apoya.
4. **Verani**: su «Estudio» son cadenas de TV; van a `producers`, nunca a `studios`.
5. **Unificar sin duplicar**:
   - Una sola definición por cosa. Una fuente nueva solo rellena el esquema, sin código propio.
   - Antes de escribir una comparación, buscar la existente (`AnilistMatcher`, `AnilistCompare`) y reutilizarla. Un dato nuevo de comparación se añade en `AnilistCompare.compare` y en ningún otro sitio.
6. **Cambiar el matcher**: primero medir, avisar con los números y solo entonces tocar `AnilistMatcher`. Subir `VERSION` vuelve a emparejar todas las filas automáticas; lo que decidió el usuario (`origen = usuario`) no se toca. Cada lote nuevo necesita autorización para publicar.

---

## 5. Herramientas y Flujo de Trabajo

Las utilidades viven en `tools/` (se ejecutan desde la raíz y están listadas en `tools/README.md`). Los conectores del arnés rsc están en `tools/`. Toda herramienta nueva se guarda en `tools/` con su cabecera de uso y una fila en el README; los datos que procesa van a `backups/`, que git ignora.

1. **Publicar (`tools/ship.js`)**:
   - `check [--exclude F] [--add F]`: IPs, usuario, secretos, finales de línea, pruebas y compilación; imprime el SHA a auditar. Los ficheros nuevos se pasan con `--add` y los ajenos con `--exclude` (`CLAUDE.md`, `THIRD_PARTY.md` y este fichero, que reformatea markdownlint).
   - Auditoría independiente con el agente `auditor-bee` (solo lectura). Sin bloqueantes y con tests en verde.
   - `publish -m … --audited SHA --trailer … [--install]`: commit, push sin `--force` verificado con `ls-remote` e instalación. Cualquier cambio posterior, hasta de documentación, cambia el SHA: repetir `check`.
   - `docs -m MSG RUTA…` cierra lotes de documentación con commit local (rechaza `CLAUDE.md`, `THIRD_PARTY.md` y este fichero) y `push [--audited SHA]` publica commits ya hechos.
2. **La Shield (`tools/tv.js`)**:
   - `deploy` instala con `-f` y comprueba proceso, FATAL y ANR. Avisar al usuario antes de instalar **cualquier** paquete, aunque sea de depuración: una app vacía con el mismo nombre se confunde con datos borrados.
   - Ante un «datos borrados», primero `status` y `pm list packages | grep kaizen`; no restaurar nada sobre una app sana.
   - `status`, `health`, `logs`, `ficha`, `export-fichas`, `fill-fichas`, `awake`, `open`, `series` y `bench.js` (arranque en frío). `backup --confirm` hace la copia verificada en `backups/tv-<fecha>` antes de tocar datos.
3. **Auditorías (`tools/audit/`)**: `python tools/audit/audit.py TEMA` (`unions`, `slugs`, `match`, `pending`, `check-migration`, `unmerge`; `format_search.py`, `ficha_sample.py`, `ficha_keys.py` aparte). Todas son de solo lectura.
4. **Código muerto (`tools/audit/code_graph.py`)**: pasar `dead` y `unused` antes de publicar; no debe haber muertos ni imports, variables o parámetros nuevos sin usar.
5. **Barra invertida y finales de línea (`tools/backslash.py`)**: usar `put`, `sub` o `check` para código con `\` y `eol check` para CRLF/LF; la consola y los heredoc se comen las barras.
6. **Documentación**: descubrimientos y decisiones en `docs/wiki/log.md`, abiertos en `docs/wiki/pendientes.md`, y réplica con `node tools/basic-memory/sync_docs.js`. Las skills `kaizen-cierre-docs`, `kaizen-informe-emparejado` y `kaizen-salud-tv` envuelven los tres cierres habituales.

## Relacionado

- [architecture.md](../architecture.md): el diseño que estas reglas protegen.
- [stack.md](../stack.md): versiones y variantes de compilación.
- [CODEBASE-MAP.md](../../CODEBASE-MAP.md): dónde está cada cosa.
- [log.md](../log.md): decisiones y descubrimientos.
