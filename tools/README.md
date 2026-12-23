# Herramientas de Kaizen (`tools/`)

Carpeta unificada de utilidades, scripts de mantenimiento, herramientas de auditoría y conectores de hardware/servicio para **Kaizen**. Todas las herramientas se ejecutan desde la **raíz del repositorio** (`./` en Linux/macOS o PowerShell en Windows).

---

## Índice Rápido

1. [Control y Despliegue en Android TV (`tv.js`)](#1-control-y-despliegue-en-android-tv-tvjs)
2. [Publicación y Auditoría de Código (`ship.js`)](#2-publicación-y-auditoría-de-código-shipjs)
3. [Medición de Rendimiento y Arranque (`bench.js`)](#3-medición-de-rendimiento-y-arranque-benchjs)
4. [Semillas Portables y Firma de Catálogo](#4-semillas-portables-y-firma-de-catálogo)
   - [`make-catalog-seed.py`](#make-catalog-seedpy)
   - [`make-links-seed.py`](#make-links-seedpy)
   - [`sign-sources.sh`](#sign-sourcessh)
5. [Pruebas de Vídeo y Extracción Web](#5-pruebas-de-vídeo-y-extracción-web)
   - [`probe_servers.py`](#probe_serverspy)
   - [`ficha-preview.sh`](#ficha-previewsh)
6. [Depuración y Registro](#6-depuración-y-registro)
   - [`retrace.js`](#retracejs)
   - [`net-watch.js` y `pc-ping.js`](#net-watchjs-y-pc-pingjs)
7. [Suite de Auditorías (`tools/audit/`)](#7-suite-de-auditorías-toolsaudit)
   - [`audit.py`](#auditpy-orquestador-principal)
   - [`code_graph.py`](#code_graphpy)
   - [`unused_resources.py`](#unused_resourcespy)
   - [`query_plans.py`](#query_planspy)
   - [`ficha_sample.py` y `ficha_keys.py`](#ficha_samplepy-y-ficha_keyspy)
   - [`format_search.py`](#format_searchpy)
   - [`caratulas.py`](#caratulaspy)
8. [Edición, Formato y Utilidades de Desarrollo](#8-edición-formato-y-utilidades-de-desarrollo)
   - [`edit.py`](#editpy)
   - [`backslash.py`](#backslashpy)
   - [`audit-diff.js`](#audit-diffjs)
   - [`test-count.js`](#test-countjs)
   - [`vscode-java.js`](#vscode-javajs)
   - [`vscode-extensions.ps1`](#vscode-extensionsps1)
   - [`animeoteca-sinopsis.console.js`](#animeoteca-sinopsisconsolejs)
   - [`animeoteca-api-sniffer.console.js`](#animeoteca-api-snifferconsolejs)
   - [`animeoteca-traducir.console.js`](#animeoteca-traducirconsolejs)
   - [`make_brand.py`](#make_brandpy)
9. [Conector ADB (`tools/adb-device/`)](#9-conector-adb-toolsadb-device)

---

## 1. Control y Despliegue en Android TV (`tv.js`)

Herramienta principal de interacción directa con el **tvbox** (u otro Android TV) a través de ADB. Conecta automáticamente usando `ADB_DEVICE` configurado en `tools/adb-device/.env` o la variable de entorno del sistema.

```bash
node tools/tv.js SUBCOMANDO [OPCIONES]
```

### Subcomandos Disponibles

| Subcomando | Propósito | Opciones / Argumentos | Requiere «Control por ADB» |
|---|---|---|:---:|
| `deploy` | Compila (opcional), instala con `-r -f` (almacenamiento interno), arranca la app y valida que esté viva sin crashes (`FATAL EXCEPTION` / `ANR`). | `--build`: compila `:app:assembleTv` antes de instalar.<br>`--apk <ruta>`: usa un APK concreto (por defecto `app/build/outputs/apk/tv/app-tv.apk`).<br>`--wait <seg>`: espera tras arrancar antes de comprobar (por defecto 10 s).<br>`--device <IP:puerto>`: sobrescribe el dispositivo objetivo. | No |
| `open` | Despierta la pantalla (`KEYCODE_WAKEUP`) y abre Kaizen en primer plano (`LEANBACK_LAUNCHER`). Comprueba que el proceso quede activo. | Ninguna | No |
| `logcat` | Muestra el logcat filtrado en vivo en la terminal: `Kaizen:V`, `CrashGuard:V`, `ErrorLog:V`, `AndroidRuntime:E`. | Ninguna | No |
| `clear-logcat` | Limpia el buffer circular del logcat en la TV (`adb logcat -c`). | Ninguna | No |
| `logs` | Descarga `debug.jsonl` (JSON Lines), su versión plana `debug.log` y el logcat a `backups/tv-logs/<fecha>/`. Resume en pantalla los fallos por tipo, errores del gestor único (E01…), origen y webs caídas con su código HTTP. | `--out <carpeta>`: carpeta de destino.<br>`--lines <N>`: líneas de logcat a capturar (por defecto 3000). | No |
| `awake` | Controla la suspensión del tvbox para tareas largas en segundo plano (p. ej., sincronización masiva o emparejado AniList). | `on`: pone pantalla encendida indefinida, guarda los valores previos en `backups/tv-awake-anterior.json`.<br>`off`: restituye exactamente los ajustes del sistema previos.<br>`status`: muestra los tiempos de apagado y estado actual. | No |
| `health` | Informe integral de salud de la app (solo lectura). Cuenta patrones críticos en los registros (`readNBytes`, `HostGate`, aplazadas, `HTTP 403/404`, crashes) y los compara con el informe anterior en `backups/health/`. | `--no-logs`: usa el último registro descargado sin volver a conectar a la TV. | Recomendado |
| `backup` | Ejecuta la copia completa de la app (`BACKUP` por ADB), espera a que se genere en la TV, la descarga con `adb pull` a `backups/tv-<fecha>` y valida su integridad y descompresión. | `--confirm`: sin este flag solo muestra el plan de copia sin escribir nada. | **Sí** |
| `status` | Consulta los recuentos internos de la app por ADB: favoritos, historial de vistos, fichas descargadas de AniList y fichas de las webs (`WebFicha`). | Ninguna | **Sí** |
| `export-fichas` | Exporta todas las fichas de AniList (`AnimeFicha`) de `catalog-db` a `backups/fichas/fichas-anilist-<fecha>.jsonl.gz`, espera a que termine de escribirse en la TV y la comprueba en el PC. | Ninguna | **Sí** |
| `fill-fichas` | Abre en la TV las fichas de las webs que están por revisar con AniList y no tienen datos locales, a ritmo controlado (1,5 s), con pausas `HostGate` y repartidas entre fuentes. | `--limit <N>`: máximo de fichas a procesar (1 a 200, por defecto 20).<br>`--fuente <id>`: filtra por una fuente concreta. | **Sí** |
| `ficha` | Consulta los datos guardados en `WebFicha` (con el mismo código `WebFichaQuery` de la app) por cualquier coincidencia de nombre o ruta JSON. | `NOMBRE [RUTA] [--resuelta]`<br>`NOMBRE`: texto a buscar (título, sinónimo, etc.).<br>`RUTA`: campo o subruta (ej. `generos`, `anio`, `web.score`).<br>`--resuelta`: si está enlazada, prioriza datos de AniList completando con la web. | **Sí** |
| `audit/orphans.py` | Primera evaluación de huérfanos: carpetas regenerables, ficheros seguidos sin ninguna mención, y tamaño/edad de lo no recuperable (backups, worktrees). Solo lee, no borra. | `--days <N>`: edad a partir de la cual lista lo antiguo (30). | No |
| `shot` | Captura lo que hay ahora en pantalla de la Shield y la guarda en `backups/capturas/shield-<fecha>.png`. No toca nada. | — | No |
| `series` | Abre directamente en pantalla *Configuración › Biblioteca › Por revisar › Dudas de AniList*. Consulta AniList y resuelve automáticamente lo evidente hasta la primera ambigüedad. | `--wait <seg>`: tiempo de espera antes de la captura (por defecto 12 s).<br>`--shot`: guarda captura de pantalla en `backups/capturas/`. | No |
| `decisions` | Decisiones sobre las dudas de AniList entre equipos (acción `DECISIONS`). | Sin flags: estado (interruptor, decisiones guardadas, «no» antiguos).<br>`enable` / `clean` con `--confirm`: enciende la aplicación o elimina los «no» antiguos (exige copia verificada hecha antes); sin `--confirm` no hacen nada.<br>`disable`: apaga la aplicación. | **Sí** (`enable` y `clean`) |
| `anilist-auto` | Revisa sin pantalla las series dudosas con AniList. | Sin flags: muestra el avance.<br>`--start`: cuenta cuántas se aceptarían, descartarían o preguntarían sin escribir.<br>`--start --apply --confirm`: crea una copia de seguridad previa, guarda los enlaces claros y reagrupa el catálogo. | **Sí** |
| `settings` | Lista todos los ajustes del usuario configurables por ADB, con sus valores actuales y opciones permitidas. | Ninguna | **Sí** |
| `setting` | Lee o modifica un ajuste validado contra la lista cerrada de `AdbSettings`. | `NOMBRE [VALOR]`: si se omite valor, lee el ajuste. | **Sí** |
| `sources` | Lista las fuentes activas/inactivas, permite activar/desactivar una fuente o medir la latencia y estado de todas las activas. | `[ID on\|off \| --check]`<br>Sin argumentos: lista fuentes.<br>`animeav1 off`: desactiva la fuente.<br>`--check`: mide respuestas reales. | **Sí** |
| `store` | Lista los ficheros de preferencias administrados por `KaizenStore` (ajustes, estado, caché, secretos), número de claves y tamaño. Detecta ficheros huérfanos o no registrados. | Ninguna | **Sí** |
| `calls` | Consulta el histórico de llamadas HTTP realizadas a cada dominio en el día, separando uso interactivo de tareas en segundo plano. | `--day AAAA-MM-DD`: filtra por fecha (por defecto hoy).<br>`--urls`: muestra las rutas completas (solo de fuentes, nunca con parámetros). | **Sí** |
| `warp` | Comprueba el estado del túnel WARP (WireGuard exclusivo para Kaizen: modo, cuenta, estado de VPN). | `--evaluate`: fuerza la evaluación y conexión inmediata según el modo configurado. | **Sí** |
| `errors` | Resumen de los errores producidos durante la sesión clasificados por el gestor único (códigos E01 a E99). | Ninguna | **Sí** |
| `bypass` | Muestra el estado del bypass de Cloudflare, cookies almacenadas y vigencia de sesiones de navegador. | Ninguna | **Sí** |
| `laliga` | Comprueba si alguna fuente activa resuelve actualmente a una IP bloqueada por partidos de LaLiga (según lista dinámica de `hayahora.futbol`). | Ninguna | **Sí** |
| `image-misses` | Informa de las imágenes inexistentes (404/410) recordadas para evitar reintentos innecesarios durante 7 días. | `--clear`: vacía la caché de imágenes fallidas. | **Sí** |
| `clear-cache` | Limpia la base de datos de caché (`cache-db`) de la aplicación. | `--confirm`: requiere confirmación para ejecutar. | **Sí** |
| `clear-log` | Vacía el registro de depuración (`debug.jsonl`) en el almacenamiento de la app. | `--confirm`: requiere confirmación para ejecutar. | **Sí** |
| `reset-settings` | Restablece los ajustes a los valores de fábrica predeterminados. | `--confirm`: requiere confirmación para ejecutar. | **Sí** |

> [!NOTE]
> Para los comandos marcados con **«Requiere Control por ADB»**, es imprescindible activar previamente la casilla en la TV: *Configuración › Depuración › Control por ADB*.

---

## 2. Publicación y Auditoría de Código (`ship.js`)

`tools/ship.js` garantiza que ningún cambio se publique sin comprobación rigurosa de secretos, IPs locales, pruebas unitarias y compilación de producción, generando un identificador criptográfico (`SHA`) inmutable para auditoría.

```bash
node tools/ship.js SUBCOMANDO [OPCIONES]
```

### Subcomandos

1. **`check`**:
   Ejecuta la verificación previa de seguridad y salud del repositorio:
   ```bash
   node tools/ship.js check [--add ruta ...] [--add-new] [--exclude ruta ...] [--skip-tests]
   ```
   - Detecta y bloquea IPs locales privadas, nombres de usuario de host, ficheros `.env`, keystores o contraseñas.
   - Ejecuta las pruebas unitarias: `./gradlew --no-daemon :app:testDebugUnitTest`.
   - Compila la variante de producción TV: `./gradlew --no-daemon :app:assembleTv`.
   - Genera el SHA único del parche en `build/ship-check.json`.
   - `--add-new`: incluye automáticamente todos los archivos sin seguimiento (untracked).

2. **`publish`**:
   Publica el cambio previamente auditado mediante un commit y push verificado:
   ```bash
   node tools/ship.js publish -m "Mensaje del commit" --audited <SHA> [--trailer "Co-Authored-By: ..."] [--install]
   ```
   - Exige que el árbol coincida exactamente con el SHA auditado.
   - Realiza `git push` asegurando que no se use `--force` y que sea un avance rápido (*fast-forward*).
   - `--install`: tras el push exitoso, despliega automáticamente el APK en la TV (`tv.js deploy`).

3. **`docs`**:
   Cierre exclusivo de documentación con commit local (sin push):
   ```bash
   node tools/ship.js docs -m "Mensaje de documentación" RUTA [RUTA ...] [--no-sync] [--dry-run]
   ```
   - Verifica finales de línea y datos sensibles.
   - Si hay un replicador de documentación local configurado, lo ejecuta (es opcional y no se versiona).
   - Rechaza archivos sensibles como `constitution.md`, `CLAUDE.md` o `THIRD_PARTY.md`.

4. **`push`**:
   Publica commits locales acumulados (por ejemplo, creados con `docs`):
   ```bash
   node tools/ship.js push [--audited <SHA>]
   ```
   - Comprueba el rango `origin/<rama>..HEAD`, verifica pruebas si hubo cambios en código o Gradle y sube los cambios.

---

## 3. Medición de Rendimiento y Arranque (`bench.js`)

Proporciona mediciones científicas y repetibles del tiempo de arranque en frío (*cold start*) y del consumo de CPU en reposo directamente sobre el tvbox:

```bash
node tools/bench.js start [--runs 5] [--idle 90] [--device IP:puerto]
```

- **Mecánica**: Realiza `am force-stop` seguido de `am start -W` midiendo `TotalTime`, `ThisTime` y `WaitTime`. Durante los siguientes `--idle` segundos muestrea el uso de CPU leyendo `/proc/PID/stat` cada 5 segundos.
- **Resultado**: Informa de la mediana, mínimo y máximo del arranque, pico de CPU, segundos por encima del 50% y tiempo hasta estabilización por debajo del 15%.
- **Recomendación**: La TV debe estar despierta (`node tools/tv.js awake on`) y sin reproducción activa.

---

## 4. Semillas Portables y Firma de Catálogo

### `make-catalog-seed.py`
Genera el fichero portable y firmado del catálogo unificado (`catalogo-unificado.json.gz` y `catalogo-unificado.sig`) para instalaciones limpias o sincronización remota:

```bash
python tools/make-catalog-seed.py <catalog-snapshot.json.gz> <anilist-links.json.gz> <carpeta-salida> [--no-sign] [--publish <repo-sources>]
```
- **Entrada**: Snapshot del catálogo y copia de enlaces extraídos con `node tools/tv.js backup`.
- **Salida**: Catálogo agrupado por IDs neutros de AniList (sin identificadores locales de base de datos) y firmado con clave ECDSA P-256 (`~/.android/kaizen-sources-signing.pem` o `KAIZEN_SOURCES_KEY`).
- `--no-sign`: escribe el archivo comprimido sin firmar (solo para inspección).
- `--publish [<ruta>]`: copia automáticamente el catálogo y su firma al repositorio satélite `kaizen-sources`. Sin ruta usa `sources-repo/`, el clon de ese repositorio dentro del proyecto (ignorado por git; tiene su propio commit y push).

### `make-links-seed.py`
Genera y firma la semilla inicial de enlaces de AniList (`enlaces-anilist.json.gz` + `.sig`):

```bash
python tools/make-links-seed.py <anilist-links.json.gz> <carpeta-salida> [--matcher N]
```
- Filtra exclusivamente enlaces automáticos de alta fiabilidad (`seguro`, `probable`, etc.), omitiendo uniones manuales del usuario.

### `sign-sources.sh`
Regenera el índice firmado de las fuentes (`app/src/main/assets/sources/index.json` y `index.json.sig`):

```bash
bash tools/sign-sources.sh [--publish <ruta-repo-sources>]
```
- Lee todos los JSON de fuentes, calcula sus hashes SHA-256, crea el manifiesto de versión y lo firma criptográficamente con ECDSA P-256.

---

## 5. Pruebas de Vídeo y Extracción Web

### `probe_servers.py`
Prueba rápida desde el PC para verificar la disponibilidad y extractores de servidores de vídeo (VidHide, Filemoon, MixDrop, Savefile, Dood, etc.) contra capítulos reales:

```bash
python tools/probe_servers.py [URL_DE_CAPITULO ...]
```
- Resuelve utilizando DNS sobre HTTPS (DoH 1.1.1.1) para saltar bloqueos locales.
- No ejecuta JavaScript; desempaca algoritmos `p,a,c,k,e,d` mediante análisis léxico en Python.
- Si se ejecuta sin argumentos, analiza una lista curada de capítulos de prueba en `DEFAULT_PAGES`.

### `ficha-preview.sh`
Vista previa sin instalación ni acceso a base de datos de lo que extraería el scraper de Kaizen:

```bash
bash tools/ficha-preview.sh <URL_DE_LA_FICHA>
```
- Descarga la página web y la ejecuta a través del motor real de la app (`JsExtractor` con Rhino, `SourceSpec` y `readFicha`) mediante la suite de tests unitarios JVM (`FichaPreviewTest`).
- Imprime la estructura `WebFicha` completa generada con todas sus columnas indexadas y la entidad `Series` resultante.

---

## 6. Depuración y Registro

### `retrace.js`
Desofusca trazas de excepciones generadas por compilaciones minificadas con R8 en el tvbox:

```bash
node tools/retrace.js save
node tools/retrace.js trace <RUTA_A_DEBUG_LOG>
```
- `save`: Almacena el `mapping.txt` de la última compilación en `backups/mapping/<id>.txt` indexado por su `pg_map_id`.
- `trace`: Analiza un fichero de registro (`debug.log`), detecta los IDs de compilación (`r8-map-id-XXXXXXXX`) y traduce automáticamente la pila de llamadas utilizando la herramienta `retrace` del Android SDK.

### `net-watch.js` y `pc-ping.js`
Vigilan la red para distinguir un corte del Wi-Fi de la TV, del router, del DNS, de la salida a Internet o de una web concreta:

```bash
node tools/net-watch.js [--interval 60] [--hosts a.com,b.com] [--out carpeta]   # se queda corriendo; Ctrl+C para parar
node tools/net-watch.js --once                                                  # un solo ciclo
node tools/net-watch.js --summary                                               # cortes, fallos por destino y latencias
node tools/pc-ping.js [--interval 2] [--target 1.1.1.1]                         # lo mismo, desde el PC, para comparar
```
- `net-watch.js` lanza **desde la TV**, por ADB y una vez por ciclo: ping al router, al DNS de la red y a `1.1.1.1` (dos paquetes cada uno: el primero tras reposo revela si el Wi-Fi «duerme»), conexión TCP al puerto 443 de varias webs, señal Wi-Fi y si la TV estaba despierta. Una línea JSON por ciclo en `backups/net-watch/AAAA-MM-DD.jsonl` (sin la IP del dispositivo). No cambia nada en la TV. `--hosts` solo admite letras, cifras, puntos y guiones.
- `pc-ping.js` anota desde el PC cada caída y recuperación de `1.1.1.1` (`backups/net-watch/pc-ping-*.log`). Si el PC y la TV pierden la salida a la misma hora, el corte es del router o del operador y no de la TV.
- La lectura del dispositivo (`ADB_DEVICE`) está en `tools/lib/adb-device.js`, compartida con `tv.js`.

---

## 7. Suite de Auditorías (`tools/audit/`)

Conjunto de utilidades de solo lectura para auditar la base de datos, relaciones de AniList y salud del código fuente.

### `audit.py` (Orquestador Principal)
Punto de entrada unificado para todas las auditorías sobre volcados de datos:

```bash
python tools/audit/audit.py TEMA [ARGUMENTOS]
```

| Tema | Módulo Subyacente | Qué Audita |
|---|---|---|
| `unions` | `unions.py` | Series unidas, manuales (decisión *unir* del usuario, o sus `merges` en copias v2) frente a automáticas (AniList), y separaciones del usuario que chocan con una serie unida (deben ser 0). Copias v3: decisiones de `rules` por id de ficha y series de la fotografía del catálogo; copias v2: `series-ledger.json.gz`. |
| `groups` | `wrong_groups.py` | Lista los grupos de fichas que juntan animes distintos de AniList (enlace aplicado), clasificados «distinta» o «franquicia» (heurística), y escribe los JSON de la acción ADB `SPLIT`: cada parte queda separada de las demás (decisiones *separar*). Los grupos salen de `groups` de la copia (v2) o, en las copias de la app 6.3.0 (sin `groups`), de `catalog-snapshot.json.gz` de la misma carpeta (fotografía semanal: puede ir por detrás); sin ninguna de las dos fuentes sale con error, nunca con «0 sospechosos». Módulo común: `groups_source.py`. Solo lectura. |
| `quality` | `join_quality.py` | Calidad de las uniones con AniList en tres capas (enlace ficha→anime, serie, cobertura): porcentaje y CSV por tipo de error: A1/A2 series con animes distintos, B anime repartido en varias series, C1-C3 slug que no encaja con su anime (C3 sin respaldo de otra ficha), E mismo slug con animes distintos según la fuente, D1/D2 fichas sin anime. Pide a AniList solo ids (50 por petición, caché en `--cache`; `--no-fetch` usa solo la caché) y acepta `--split` para marcar lo que un plan SPLIT ya cubre. `python tools/audit/audit.py quality backups/tv-<fecha> --cache tmp_calidad/anilist-media.json --out tmp_calidad/informe`. Solo lectura. |
| _(retirada)_ | `ReproUnionesTest` (borrada en T018 de uniones-portables) | Reproducía el reagrupado con el código viejo (libro de ids por contador y `titles.json`). La sustituye `ReproUnionesV3Test` (fila siguiente), que usa `Partition`, `Migration` y `RulesSync`. |
| _(prueba JUnit, no es un tema de `audit.py`)_ | `app/src/test/java/app/kaizen/source/ReproUnionesV3Test.kt` | Regresión de las uniones con el código nuevo (`Partition`, `Migration`, `RulesSync`): parte de las decisiones migradas de dos copias de la TV, mete los ficheros antiguos de la NAS en los dos órdenes (no deben mover ninguna serie; con el código viejo movían 8), tres «reinicios» y las decisiones del otro equipo en los dos órdenes, y escribe el estado simulado de cada equipo como carpeta de copia (`kaizen-backup-*.json` con `groups` y `anilist-links.json.gz`) para `python tools/audit/audit.py groups <carpeta>`, que debe dar 0 sospechosos. Variables: `REPRO_DIR` y `REPRO_DIR2` (copias de los dos equipos), `REPRO_NAS` (carpeta con los `kaizen-estados-*.json`), `REPRO_OUT` (salida; por defecto `tmp_calidad/repro-<fecha>`), rutas absolutas. Sin variables no hace nada. |
| _(prueba JUnit, medición)_ | `app/src/test/java/app/kaizen/source/EscalaPuntuacionMedicionTest.kt` | Solo lectura: recalcula con el `AnilistMatcher` real la puntuación de cada enlace de una copia (`REPRO_LINKS_FILE`, `REPRO_FICHAS` de `tv.js export-fichas`, `REPRO_OUT`) y la compara con una escala que solo resta (sin los bonos de +0,03 por temporada, año y formato). Escribe `escala-puntuacion.csv`; sin las variables se omite. |
| *(suelto)* | `check_followledger.py` | Comprueba en SQLite, con el esquema real de `user-db` (último `app/schemas/.../UserDB/N.json`), que `UserRows.followLedger` no pierde favoritos ni vistos cuando una ficha sale de una serie y otra entra en el mismo id en la misma operación: reproduce el SQL viejo (pierde las filas de la que entra) y el nuevo en dos fases (no pierde nada). `python -I tools/audit/check_followledger.py`; sale con 1 si el nuevo pierde algo o si el viejo ya no reproduce el fallo. Solo lectura (base en memoria). |
| *(suelto)* | `best_coverage.py` | Cobertura de un «Mejores» hecho desde AniList: pide a AniList el top por nota (API pública, cabecera genérica, 6 peticiones; con `--sin-red` usa el top guardado con `--guardar`) y lo cruza con una copia de la TV: cuántos animes se resuelven a una sola serie, a varias (hoy repetirían), solo a enlaces dudosos o a ninguna. `python -I tools/audit/best_coverage.py backups/tv-<fecha> --top 300`. Solo lectura. |
| `slugs` | `slugs.py` | Audita los marcadores de temporada, parte y OVA en los slugs de las fuentes para detectar patrones no soportados por el analizador. |
| `match` | `match.py` | Evalúa sobre una muestra cuántas series del catálogo local podrían enlazarse automáticamente con AniList. |
| `pending` | `pending.py` | Analiza las fichas que permanecen «por revisar» y proyecta cuántas se resolverían con cambios en el matcher. |
| `unmerge` | `unmerge.py` | Compara un volcado anterior y uno posterior para generar el fichero JSON que deshace uniones erróneas mediante la acción ADB `SPLIT`. |
| `check-migration` | `check_migration.py` | Simula con SQLite en memoria las migraciones de Room (`user-db` 7→8 y `cache-db` 15→16) contra los esquemas exportados. |

### `code_graph.py`
Analizador estático de dependencias y código muerto sobre `app/src/main`:

```bash
python tools/audit/code_graph.py dead [--apply]
python tools/audit/code_graph.py unused [--apply-imports --yes]
python tools/audit/code_graph.py dups [--min 6] [--top 40] [--scope app/src/main]
python tools/audit/code_graph.py big [--top 25] [--by lines|depth] [--scope app/src/main]
python tools/audit/code_graph.py html [--out backups/code-graph/]
python tools/audit/code_graph.py who <CLASE_O_FUNCION>
python tools/audit/code_graph.py deps <CLASE_O_FUNCION>
```
- `dead`: Localiza funciones, clases y constantes inalcanzables. Con `--apply` elimina el código muerto. Respeta las excepciones definidas en `tools/audit/code_graph_keep.txt`.
- `unused`: Detecta imports sin referencias. Ignora los que Kotlin usa sin nombrarlos (`getValue`, `setValue`, `iterator`, operadores, `componentN`). Solo borra con `--apply-imports --yes` y deja copia en `backups/code-graph/`. Cuidado: puede marcar uno que se usa por una extensión (hoy `SpecSources` en `AnilistSeed` y `CatalogSeed`); compilar tras aplicar.
- `dups`: Bloques de código idénticos en 2 o más sitios (sin comentarios ni imports) y las líneas que se ahorrarían extrayéndolos. Solo texto, no necesita el análisis PSI.
- `big`: Las funciones más largas (`--by lines`) o más anidadas (`--by depth`: nivel máximo de llaves), para decidir dónde mirar al refactorizar. Heurística por llaves; en Compose la interfaz anida por naturaleza (`Column { Row { … } }`), así que la profundidad importa sobre todo en lógica.
- `html`: Genera un visualizador web interactivo de dependencias del proyecto.

### `release.js`
Automatiza el flujo completo de publicar (comprobar, auditar, commit, push, release en GitHub e instalar) en dos órdenes, sin saltarse ninguna barrera de `ship.js`:

```bash
node tools/release.js prepare [--add ruta]... [--exclude ruta]... [--prev SHA_ANTERIOR]
node tools/release.js ship --audited SHA -m "mensaje" --tag vX.Y.Z [--notes "novedades"] [--devices IP:5555,IP:5555] [--no-release] [--no-install] [--trailer "Co-Authored-By: …"]
```
- `prepare`: `ship.js check` (pruebas, compilación, escaneo de IPs/secretos) y `audit-diff.js` (con delta si pasas `--prev`). Imprime el SHA y la ruta del diff **para un auditor independiente**; la auditoría no se automatiza a propósito (la hace otra instancia que lee el diff y sin su «APROBADO» no se sigue).
- `ship`: con el SHA aprobado hace `ship.js publish` (commit, push sin force, verificación con `ls-remote`), luego el **release** y por último la **instalación**:
  - release: comprueba con `apksigner` que el APK está firmado con el **mismo certificado** que el del release (si no, no sube nada), lo sube: si la etiqueta no existe crea una **release nueva** (`--notes`, etiqueta en el commit publicado; sube antes `versionName`/`versionCode`), y si existe sustituye su APK con `gh release upload --clobber`, sustituye en las notas el SHA-256 del APK y anota el commit, y verifica que el hash que guarda GitHub coincide con el del fichero local. **La etiqueta no se mueve** (sería reescribir una referencia publicada): las notas dicen de qué commit sale el APK.
  - instalación: en cada equipo de `--devices` (o, sin ello, el de `tools/adb-device/.env`): `adb install -r -f`, abre la app, espera 10 s y comprueba proceso, FATAL y ANR.
- Las IPs de las teles no se guardan en el repositorio: se pasan con `--devices`. Cada fallo detiene el proceso diciendo qué paso falló y qué quedó ya hecho. Precondiciones: `gh` con sesión, `adb` en el PATH y `apksigner` en el SDK de Android.

### `mem-scenario.js`
Mide la memoria de la app en una tele (`dumpsys meminfo`) en un escenario repetible, para comparar antes y después de un cambio:

```bash
node tools/mem-scenario.js --device IP:puerto [--label antes] [--rows 60]
```
- Escenario (mando simulado con `input keyevent`, sin pulsar OK sobre ninguna tarjeta: no reproduce nada ni cambia datos): cierra la app, la abre y espera 45 s (**reposo**); Últimos vistos y baja `--rows` filas (**tras scroll**); Inicio y espera 10 s (**segundo plano**); vuelve a abrirla (**al volver**).
- De cada punto anota PSS total, heap de Java y heap nativo (MB) y el pid (avisa si el proceso se reinició). Guarda `backups/mem-<etiqueta>-<equipo>.json` (carpeta ignorada por git).
- Si la pantalla está dormida la despierta y la deja dormida al acabar. **Limitaciones:** una pasada es ruidosa (el pico tras el scroll varió de 292 a 405 MB entre pasadas idénticas en el tvbox según cuándo corre el recolector): comparar con varias pasadas; no mide el reproductor; la automatización de Home Assistant puede cerrar la app durante la prueba.

### `unused_resources.py`
Inspecciona recursos XML en `res/values*` que no son referenciados en ningún composable o diseño:
```bash
python tools/audit/unused_resources.py [--apply]
```

### `query_plans.py`
Ejecuta `EXPLAIN QUERY PLAN` sobre cada consulta `@Query` de Room contra los esquemas exportados para detectar escaneos completos de tabla (*full table scans*):
```bash
python tools/audit/query_plans.py
```

### `ficha_sample.py` y `ficha_keys.py`
- `ficha_keys.py <URL_O_HTML> [MARCA]`: Inspecciona las claves JSON reales enviadas por fuentes `jsData` (ej. animeav1) en la ficha de una serie.
- `ficha_sample.py <BASE> <N> <URL_LISTADO> ...`: Muestrea $N$ fichas reales para resumir diversidad de campos (estado, categorías) antes de definir un scraper.

### `format_search.py`
Evalúa si las búsquedas en AniList filtradas por formato (`movie`, `ova`, `special`) resuelven correctamente entradas que antes chocaban con series de TV:
```bash
python tools/audit/format_search.py <LINKS.json.gz> <FICHAS.jsonl.gz>
```

### `caratulas.py`
Mide si la carátula de la web sirve para reconocer el anime de AniList (huella perceptual dHash). Compara series ya emparejadas de una copia de la TV con su ficha, con otra al azar, con la de nombre más parecido y con una versión de baja calidad. Descarga imágenes de las webs y de AniList (de una en una, con pausa); no escribe nada en la app. Necesita Pillow:
```bash
pip install --target <CARPETA_LIBS> pillow
python tools/audit/caratulas.py backups/tv-<fecha> <CARPETA_CACHE> --libs <CARPETA_LIBS> [--muestra 150]
```

---

## 8. Edición, Formato y Utilidades de Desarrollo

### `edit.py`
Motor de edición por lotes determinista. Respeta los finales de línea exactos de cada fichero (CRLF o LF) y garantiza codificación UTF-8:
```bash
python tools/edit.py cambios.json [--dry-run]
```
- Exige que cada bloque de texto a reemplazar aparezca **exactamente una vez** (o el número especificado), abortando la operación completa si hay discrepancias para evitar daños silenciosos.

### `backslash.py`
Protección contra problemas de escape de barras invertidas y normalización de saltos de línea:
```bash
python tools/backslash.py put FICHERO        # Escribe cambiando el marcador {BS} por \
python tools/backslash.py check FICHERO      # Busca barras invertidas rotas
python tools/backslash.py eol check          # Valida consistencia LF/CRLF frente a git HEAD
python tools/backslash.py eol fix            # Restaura finales de línea según el repositorio
```

### `audit-diff.js`
Prepara el archivo de revisión para los agentes o revisores humanos:
```bash
node tools/audit-diff.js <SHA> [--prev <SHA_ANTERIOR>]
```
- Genera `build/audit-<SHA8>.diff` con todos los cambios y ficheros nuevos añadidos.
- Con `--prev`, crea `build/audit-delta-...txt` mostrando únicamente lo modificado respecto a la revisión previa.

### `test-count.js`
Extrae el cómputo exacto de la última ejecución de pruebas unitarias:
```bash
node tools/test-count.js
# Salida: pruebas=N saltadas=N fallos=N
```

### `wiki-graph.js`
Grafo de la documentación: une las notas de `docs/` por sus enlaces markdown y lo guarda en un solo HTML.
```bash
node tools/wiki-graph.js [--root docs] [--out build/wiki-graph.html]
```
- Solo lee: no modifica ninguna nota. Sin dependencias.
- Saca título, tipo y etiquetas del frontmatter; el tamaño del nodo sigue las palabras de la nota. Busca por título o etiqueta y filtra por tipo.
- Lista los enlaces rotos (los que apuntan a ficheros que ya no existen). Los enlaces a ficheros fuera de `--root` no cuentan como rotos.
- El HTML carga Cytoscape.js 3.30.2 desde unpkg con hash SRI: hace falta internet al abrirlo.

### `vscode-java.js`
Valida la configuración del JDK en Visual Studio Code:
```bash
node tools/vscode-java.js [--fix]
```
- Detecta rutas rotas de runtime de Java tras actualizaciones de Eclipse Adoptium y las repara automáticamente.

### `vscode-extensions.ps1`
Quita de este VS Code las extensiones que Kaizen no usa (`fwcd.kotlin`, el paquete de Java menos Gradle, Maven y `android-dev-ext`). Por defecto solo hace un ensayo:
```powershell
pwsh tools/vscode-extensions.ps1                    # ensayo: enseña qué quitaría
pwsh tools/vscode-extensions.ps1 -Apply             # desinstala
pwsh tools/vscode-extensions.ps1 -Apply -JavaServer # además redhat.java
```
- Nunca toca `anthropic.claude-code` ni `google.google-antigravity`. Es un ajuste de usuario de VS Code (no del repositorio) y se revierte con `code --install-extension <id>`.

### `animeoteca-sinopsis.console.js`
Script para la **consola del navegador** (no se ejecuta con Node): pide la sinopsis de una serie a `animeoteca.com/api/anilist.php` con la misma consulta GraphQL que AniList (`Media(id, type: ANIME) { description(asHtml: false) }`) y enseña el estado HTTP, la forma de la respuesta (con o sin envoltorio `data`), el título y la sinopsis.
- Uso: abrir `https://animeoteca.com`, F12 › Consola, pegar el fichero y cambiar `ID` por el id de AniList. Hace una sola petición.
- Sirve para comparar el diseño de esa API con `AnilistClient`; no lo usa la app.

### `animeoteca-api-sniffer.console.js`
Script para la **consola del navegador**: escucha (`fetch` y `XMLHttpRequest`) las llamadas que la propia web de Animeoteca hace a `/api/` (`translate.php`, `img.php`, `anilist.php`…) y muestra método, cuerpo y el principio de la respuesta. No inventa peticiones; no registra cabeceras ni cookies.
- Uso: abrir `https://animeoteca.com`, F12 › Consola, pegarlo y usar la web sin recargar. `animeotecaLog()` resume lo capturado, `animeotecaStop()` lo desactiva y `animeotecaProbe(ruta, {method, body})` hace una petición a mano cuando ya se conoce la forma real.

### `animeoteca-traducir.console.js`
Script para la **consola del navegador**: pide la sinopsis (inglés) de una serie a `anilist.php` y se la manda a `translate.php` con `{"text": "…"}` para ver qué devuelve. Dos peticiones; solo manda `text`, sin adivinar otros parámetros.
- Uso: abrir `https://animeoteca.com`, F12 › Consola, pegarlo y cambiar `ID` por el id de AniList.

### `make_brand.py`
Genera el conjunto completo de iconos adaptativos, banners de Android TV (16:9) y recursos gráficos a partir de las imágenes maestras en `art/`:
```bash
python tools/make_brand.py
```

---

## 9. Conector ADB (`tools/adb-device/`)

- **Configuración**: `.env` (no versionado, plantilla en `.env.example`):
  ```env
  ADB_DEVICE=<IP_SHIELD>:5555
  ADB_PACKAGE=app.kaizen
  ```
- **Validación de conexión**:
  - Windows: `.\tools\adb-device\test_connection.ps1`
  - Linux/macOS: `bash tools/adb-device/test_connection.sh`

## Iconos para la Ayuda (`vector2svg.py`)

`python tools/vector2svg.py icono.xml` convierte un icono vectorial de Android en un `<svg>` en línea. Sirve para que `assets/ayuda.html` enseñe los mismos iconos que la app sin ficheros externos.

## Icono de «visto» que falta (`stale-cards.py`)

`python tools/stale-cards.py backups/tv-logs/<fecha>/debug.jsonl [--json]` resume las anotaciones «Tarjeta desfasada» del registro de la TV (solo lectura; el fichero se baja con `node tools/tv.js logs`). Cuenta, por cada vida del proceso, anotaciones, ráfagas y horas hasta la primera; si el conjunto de vistos «lo contenía» alguna vez y si el registro estaba con el mismo id de serie; y las series y capítulos que más se repiten. Lectura: anotaciones solo en procesos largos y ninguna en los cortos indican un conjunto de vistos que dejó de seguir a Room en ese proceso (la causa hallada el 15-dic-2026).
