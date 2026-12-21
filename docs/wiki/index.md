---
title: Base de conocimiento
type: index
tags:
  - rsc
  - memory
  - android-tv
  - kaizen
updated: 2026-12-12
---

# Base de conocimiento de Kaizen (`docs/wiki`)

Bienvenido a la memoria persistente del proyecto **Kaizen** gestionada a través de [rsc-harness](https://ericrisco.github.io/rsc-harness/). Este wiki proporciona contexto continuo y estructurado entre sesiones de desarrollo para agentes y desarrolladores.

Cómo está ordenada: la **guía** dice cómo es Kaizen y qué reglas sigue; la **referencia** profundiza en un tema; la **operación** recoge lo que se hace y lo que queda; el **registro** guarda la historia. Cada nota termina con una sección «Relacionado» que enlaza con sus vecinas.

## 1. Guía: cómo es Kaizen

- **[Mapa de arquitectura](architecture.md)**: cómo funciona y por qué, por concepto.
  - Módulo `:app`, el flujo de la web a la pantalla y los subsistemas (fuentes, catálogo, emparejado con AniList, bases de datos, copias y sincronización, reproducción, interfaz de TV y segundo plano).
  - Sincronización multi-dispositivo por WebDAV o carpeta de red SMB (`commons/sync/`), convergencia con lápidas y uniones con AniList que viajan con ella (`AnilistShare`).
  - Gestión de bases de datos (`CatalogDB`, `UserDB`, `CacheDB`) y copias portables (`CatalogSeed`, `SettingsBackup`).
  - Ciclo del reproductor multimedia (AFR, Media3, AniSkip con validación de duración).
- **[Mapa del código](../CODEBASE-MAP.md)**: dónde está cada cosa. Puntos de entrada, paquetes, ficheros clave, actividades, intents de ADB y receptores, herramientas y cómo comprobar un cambio.
- **[Stack tecnológico](stack.md)**: versiones de Kotlin (`2.4.21`), Java (JDK 17 Adoptium), AGP (`9.4.1`) y KSP; variantes de compilación (tipo `tv` con ABI `arm64-v8a`); entorno de prueba en hardware real (tvbox).
- **[Constitución de ingeniería](sdd/constitution.md)**: las reglas no negociables.
- **[Decisiones de las dudas de AniList entre equipos: especificación (aprobada)](sdd/specs/decisiones-dudas-entre-equipos.md)** · el «no son la misma serie» viaja entre equipos como ya viaja el «sí»; aprobada el 15-dic.
- **[Decisiones de las dudas de AniList entre equipos: plan](sdd/plans/decisiones-dudas-entre-equipos.md)** · CÓMO: registro de decisiones por ficha y anime, fichero compartido propio, guardia de escritores automáticos, aplicación con interruptor y limpieza de los «no» antiguos (T001 a T014 hechas; cierre y actos en equipos pendientes).
- **[Decisiones de las dudas de AniList entre equipos: análisis de consistencia](sdd/analysis/decisiones-dudas-entre-equipos.md)** · gate PASS tras corregir 3 hallazgos altos; queda 1 medio aceptado (canal ADB, antes de T014).
- **[Decisiones de las dudas de AniList entre equipos: verificación](sdd/verifications/decisiones-dudas-entre-equipos-2026-12-15.md)** · estado parcial: lo hecho en código y en la Shield, y lo que espera orden expresa.
- **[Uniones de series portables: propuesta](propuesta-uniones-portables.md) · [plan de actuación](plan-uniones-portables.md) · [especificación](sdd/specs/uniones-portables.md) · [plan técnico](sdd/plans/uniones-portables.md) · [análisis de consistencia](sdd/analysis/uniones-portables.md)**: por qué las uniones separadas vuelven y cómo evitarlo del todo (28-nov; especificación aprobada; análisis APROBADO; implementado y auditado en el PC; instalado y migrado en la Shield y la BRAVIA el 29-nov con la 6.3.0; T022 a T025 aprobadas el 1-dic, con la verificación y la reinstalación de la BRAVIA aún parciales: ver [progreso](sdd/progress/uniones-portables.md)).
  - Estándares obligatorios de plataforma (Android TV / Leanback).
  - Canons de navegación por D-pad, rendimiento de arranque y ciclo de catálogo.
  - Guardas contra ANRs en volúmenes ampliados / disco lento (instalación obligatoria con `-f`).
  - Pautas de depuración del APK y bypass de Cloudflare.

## 2. Referencia: un tema a fondo

- **[Emparejado con AniList](emparejado-anilist.md)**: decisiones, criterios y límites del emparejado.
- **[Esquema de la ficha de una web](webficha-esquema.md)**: la forma única que rellenan todas las fuentes (`WebFicha`).
- **[Control por ADB](control-por-adb.md)**: las veinticinco acciones del receptor, qué leen y qué escriben.
- **[Red: DNS, TLS y proxy local](red-dns-tls-proxy.md)**: qué cliente valida qué, el relevo DNS, las reglas del proxy y los límites conocidos.
- **[Calidad por servidor](../superpowers/specs/2026-12-10-calidad-servidores-design.md)**: diseño de la medición de calidad en reproducción, ordenación de servidores y pestaña de Estadísticas.
- **[Ayuda en pantalla (`ayuda.html`)](../../app/src/main/assets/ayuda.html)**: guía local integrada en `Configuración › Ayuda`, diseñada para lectura en Smart TV.
- **[Lecciones de octubre](lecciones-de-octubre.md)**: causas y trampas ya resueltas, de antes de que empezara el registro.

## 3. Operación: lo que se hace y lo que queda

- **[Pendientes](pendientes.md)**: lo que queda por hacer, comprobar o decidir (uniones portables, comprobaciones en la tele, conexión con LaLiga, sugerencias de búsqueda).
- **[Plan: títulos que se desplazan y sugerencias de búsqueda](plan-titulos-y-sugerencias.md)**: los títulos ya están (6.3.2); las sugerencias de búsqueda, sin empezar.
- **[Plan: rendimiento y refactor de consultas y tareas](plan-rendimiento-refactor.md)**: barrido de AniList, lecturas N+1 en el catálogo paginado y medición de «series parecidas», con límites para evitar trabajo duplicado y conservar resultados.
- **[Instalar Kaizen en otro equipo](instalar-en-otro-equipo.md)**: guion paso a paso para instalar la release del APK.

## 4. Registro: la historia

- **[Bitácora de actividad](log.md)**: historial cronológico de cambios, descubrimientos y sesiones de depuración.

## Herramientas del Proyecto (`tools/`)

Ver el manual completo en [Herramientas de Kaizen (`tools/README.md`)](../../tools/README.md).

- **[tv.js](../../tools/README.md#1-control-y-despliegue-en-android-tv-tvjs)**: Control directo del tvbox por ADB (instalación segura con `-r -f`, arranque, recolección de `debug.jsonl` y logcat con `logs`, modo `awake`, informes `health`, copias `backup` y consultas por ADB).
- **[ship.js](../../tools/README.md#2-publicación-y-auditoría-de-código-shipjs)**: Ciclo formal de publicación (`check` para seguridad y pruebas, `publish` verificado contra SHA auditado, `docs` para cierre de documentación).
- **[release.js](../../tools/README.md#releasejs)**: Publicación completa en dos órdenes: comprobar, commit y push, release de GitHub e instalación en las teles (la auditoría la hace otra instancia).
- **[bench.js](../../tools/README.md#3-medición-de-rendimiento-y-arranque-benchjs)**: Medición científica y repetible de tiempos de arranque en frío y consumo de CPU en la TV.
- **[make-catalog-seed.py](../../tools/README.md#make-catalog-seedpy) / [make-links-seed.py](../../tools/README.md#make-links-seedpy)**: Generación y firma ECDSA P-256 de semillas portables del catálogo unificado y de enlaces con AniList.
- **[sign-sources.sh](../../tools/README.md#sign-sourcessh)**: Firma criptográfica del manifiesto `index.json` de fuentes.
- **[probe_servers.py](../../tools/README.md#probe_serverspy) / [ficha-preview.sh](../../tools/README.md#ficha-previewsh)**: Pruebas de vídeo y previsualización de scraping desde el PC sin instalar APK.
- **[retrace.js](../../tools/README.md#retracejs)**: Desofuscación automática de pilas de error minificadas con R8.
- **[Suite de Auditorías (`tools/audit/`)](../../tools/README.md#7-suite-de-auditorías-toolsaudit)**: Orquestador `audit.py` (uniones, groups, slugs, match, pending, unmerge, check-migration) y analizador estático `code_graph.py` (código muerto y grafo de dependencias).
- **[ADB Device](../../tools/adb-device/README.md)**: Conexión TCP/IP y scripts de prueba para Android TV.
- **[Basic Memory MCP](../../tools/basic-memory/README.md)**: Réplica continua de documentación hacia servidor MCP en `<IP_BM>:8765`.
