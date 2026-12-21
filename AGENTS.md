# AGENTS.md — Protocolo de asistentes de IA para Kaizen

Este archivo reúne las instrucciones comunes para trabajar en Kaizen. Las decisiones de arquitectura y sus detalles viven en `docs/`; consulta esas fuentes antes de cambiar código.

## Orientación del proyecto

Kaizen es una aplicación Android TV para explorar y reproducir anime de varias fuentes, catalogarlo y sincronizar el estado entre dispositivos. El módulo principal es `:app`; la interfaz de TV está hecha con Compose.

Antes de empezar una tarea, consulta:

- `docs/wiki/index.md`: índice y enlaces a la memoria del proyecto.
- `docs/CODEBASE-MAP.md`: puntos de entrada, paquetes y herramientas.
- `docs/wiki/architecture.md`: arquitectura y flujo de datos.
- `docs/wiki/sdd/constitution.md`: reglas de ingeniería y decisiones no negociables.
- `docs/wiki/log.md` y `docs/wiki/pendientes.md`: actividad reciente y trabajo abierto relacionado.

No copies decisiones detalladas de AniList, catálogo, sincronización o fuentes aquí; sigue los documentos enlazados desde el índice.

## Comandos habituales

Ejecuta los comandos desde la raíz del repositorio. En Windows usa `.\gradlew.bat`; en Bash o entornos Unix usa `./gradlew`.

```bash
./gradlew --no-daemon :app:assembleTv
./gradlew --no-daemon :app:testDebugUnitTest
node tools/tv.js status
node tools/tv.js logs
```

La variante TV (`:app:assembleTv`) es la compilación objetivo. Si el cambio afecta al código o a Gradle, verifica compilación y pruebas antes de cerrar. Para cambios solo documentales no ejecutes esas tareas sin necesidad.

Las herramientas disponibles y sus opciones están en `tools/README.md`. `tools/tv.js deploy` instala el APK de TV y usa `-r -f`; antes de instalar cualquier paquete en un dispositivo, avisa al usuario. Los destinos ADB se configuran localmente mediante `ADB_DEVICE` o `tools/adb-device/.env`.

## Reglas de ingeniería

1. **Android TV:** cada elemento interactivo nuevo o modificado debe mostrar el foco y poder alcanzarse y operarse con D-pad; no dependas de pantalla táctil o ratón.
2. **Arranque y rendimiento:** evita I/O masiva síncrona en el hilo principal, especialmente durante el arranque. Usa `Dispatchers.IO` para operaciones de base de datos o ficheros que puedan bloquear.
3. **Fuentes y red:** respeta `HostGate`, las pausas y los límites de concurrencia existentes. Reutiliza el motor y los esquemas actuales antes de añadir lógica específica para una fuente.
4. **Datos y emparejado:** sigue la constitución de ingeniería y los documentos especializados. No cambies criterios de AniList ni uniones sin medir y documentar el efecto cuando así lo exija la constitución.
5. **Secretos:** no expongas ni incluyas en commits `.env`, direcciones IP privadas, `local.properties`, keystores (`*.jks`) ni contraseñas (`*.pass`). Usa los ejemplos parametrizados de la documentación.
6. **Documentación:** registra decisiones y descubrimientos relevantes en `docs/wiki/log.md`, y actualiza `docs/wiki/pendientes.md` si cambia el trabajo abierto. Sincroniza Basic Memory solo cuando corresponda al cierre documental.

## Diagnóstico en Android TV

La conexión, instalación segura, estado, registros y copias tienen comandos de más alto nivel en `tools/tv.js` (consulta `tools/README.md`). Para inspeccionar manualmente un arranque:

```bash
adb -s "$ADB_DEVICE" shell "logcat -c; monkey -p app.kaizen -c android.intent.category.LEANBACK_LAUNCHER 1; sleep 8"
adb -s "$ADB_DEVICE" shell pidof app.kaizen
adb -s "$ADB_DEVICE" shell "logcat -d | grep -E '(FATAL EXCEPTION|ANR in app.kaizen)'"
adb -s "$ADB_DEVICE" shell "logcat -d -s Kaizen:V CrashGuard:V ErrorLog:V"
```

Para tareas de publicación, sigue el flujo de `tools/ship.js` descrito en `tools/README.md`; no publiques ni despliegues como parte de una tarea de código salvo que se haya solicitado.
