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
