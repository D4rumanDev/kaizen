---
type: progress
title: Avance — decisiones de dudas entre equipos
description: Registro de las tareas implementadas del plan decisiones-dudas-entre-equipos, con su evidencia.
tags: [sdd, progress, anilist, dudas, sincronizacion]
timestamp: 2026-12-15T17:00:00Z
topic: sdd
slug: decisiones-dudas-entre-equipos
---

# Avance — decisiones-dudas-entre-equipos

Plan y tareas: [plan](../plans/decisiones-dudas-entre-equipos.md). Registro de solo añadir. Todas las pruebas con `./gradlew.bat --no-daemon :app:testDebugUnitTest`.

## T001 y T002 — 2026-12-15
- status: complete
- red: con `DecisionRules.effective` devolviendo el valor vacío, `DecisionRulesTest` fallaba en 14 de 17 pruebas por la aserción (las 3 que pasaban eran las del caso vacío)
- green: las 17 pruebas en verde con la implementación
- decisión de diseño: `effective` ya no recibe `now`; la hora de vista (`vista`) acota las fechas futuras (plan §3 corregido)
- files: `app/src/main/java/app/kaizen/source/DecisionRules.kt`, `app/src/test/java/app/kaizen/source/DecisionRulesTest.kt`
- risk: nivel 1 (previsión manual; `rsc risk` no se ejecutó: sin instalar en local); revisión por el auditor en los puntos fijados por el plan (T004, T010, T012, T014)
- controls: tests ✅ (suite completa) · build ✅ (`:app:assembleTv`) · security ✅ no aplica (código puro) · traceability ✅ (AC3, AC4, AC14, AC16, AC17, AC27, AC28)
- nota: `DecisionRules` aún no tiene llamadores en producción (los traerán T006 y T012); el comprobador de código muerto de la constitución §5.4 se pasa antes de publicar, no entre tareas

## T003 y T004 — 2026-12-15
- status: complete (pendiente de la revisión independiente que fija el plan para T004)
- red: con `merge` devolviendo siempre lo recibido y la migración vacía, `DecisionStoreTest` fallaba en 5 de 9 pruebas por la aserción
- green: las 9 pruebas en verde; Room generó `app/schemas/app.kaizen.database.UserDB/9.json` y su `createSql` coincide con el de `MIGRATION_8_9_SQL`
- migración: `python -I tools/audit/check_migration.py` ampliado con el caso 8 → 9 (SQLite sin Android): solo se copian los «sí» del usuario con fecha no fiable, los «no» antiguos, los automáticos y las dudas no, ninguna fila anterior cambia, repetirla no duplica y las columnas coinciden con el esquema 9. **No se ha probado todavía sobre una base real** (hay copias JSON en `backups/`, no un fichero SQLite); esa prueba queda para T017 en la Shield con copia verificada.
- decisión: un «no» antiguo no se toca en la migración (sigue en la tabla `Ficha`); solo la limpieza de T014 los elimina, con orden expresa
- files: `source/DecisionStore.kt`, `database/UserDB.kt` (versión 9, `MIGRATION_8_9`, `decisionStore()`), `app/schemas/.../9.json`, `tools/audit/check_migration.py`, `source/DecisionStoreTest.kt`
- risk: nivel 2 (migración de Room y datos del usuario; previsión manual, `rsc risk` no ejecutado)
- controls: tests ✅ (suite completa) · build ✅ · security ✅ no aplica (sin entrada externa) · traceability ✅ (AC26)
- hilo: `DecisionStore` no abre su propio hilo; sus llamadas deben hacerse desde `Dispatchers.IO` (las de T006, T008 y T012 lo exigen; constitución §2.2)
