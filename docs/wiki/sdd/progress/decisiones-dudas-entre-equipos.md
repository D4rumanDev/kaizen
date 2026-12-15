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

## T004 — revisión independiente — 2026-12-15
- veredicto del auditor: aprobado con reservas, sin bloqueantes. Lo que dijo no poder comprobar (compilación, carga de `UserDB` en la prueba, `identityHash` de `9.json` generado por Room) quedó comprobado en el commit `ab577cf`: compila, las pruebas pasan y el esquema lo generó Room.
- recomendaciones aceptadas para después: prueba instrumentada con `MigrationTestHelper` (no hay infraestructura de pruebas instrumentadas en el proyecto: se valora en T017) y probar el filtro de `REVISAR` contra SQL real.

## T005 y T006 — 2026-12-15
- status: complete
- red: con `DecisionShare` vacío, 14 de las 16 pruebas de `DecisionShareTest` fallaban por la aserción (las 2 que pasaban eran triviales con el esqueleto)
- green: 16 de 16 y `DecisionStoreTest` 9 de 9; además `DecisionStore.put` ya no escribe cuando no cambia nada (criterio 10)
- cubre: un «no» y un «sí» de A llegan a B con su fecha original y su fiabilidad, la hora de vista es la de quien guarda y no viaja, deshacer llega, una decisión de B más reciente que el deshacer de A se conserva, repetir no escribe (carpeta ni local), reenviar no cambia la fecha, error de lectura no escribe nada, fichero corrupto o de otra versión no se reescribe, escrituras simultáneas convergen, «deshecho» sigue deshecho tras 91 días con un equipo atrasado, decisión de ficha desconocida sin caducar, nada desaparece
- compatibilidad con la versión anterior (AC9, AC15): se comprueba que ningún filtro de nombres de la app actual (`AnilistShare.parse`, `DeviceSync.deviceOf`) casa con el fichero nuevo y que no vale como fichero de enlaces (`AnilistShare.decodeLinks` lo rechaza). **No se probó `AnilistShare.run` extremo a extremo con el fichero presente**: no hay arnés de pruebas para esa función; queda para la verificación en equipos
- files: `source/DecisionShare.kt`, `source/DecisionStore.kt`, `source/DecisionShareTest.kt`, `source/DecisionTestSupport.kt` (nuevo, comparte el DAO falso y una carpeta en memoria)
- risk: nivel 1 (previsión manual)
- controls: tests ✅ (suite completa) · build ✅ · security ✅ (solo datos; el fichero se valida y se rechaza si viene dañado) · traceability ✅ (AC1, AC5–AC12, AC15, AC23–AC25)

## T007/T008 — 2026-12-15
- status: complete
- red: 5 pruebas de `AnilistReviewTest` fallaron por aserción (el «no» seguía como fila de usuario; sin registros de sí/no/deshecho)
- green: `:app:testDebugUnitTest :app:assembleTv` BUILD SUCCESSFUL
- cambio: `AnilistReview.decide/undo` reciben `DecisionStore`; «sí» anota SI por ficha; «no» deja fila AUTO «rechazado» sin anime y anota NO; `undo` anota DESHECHO; el repositorio pasa `UserDB.INSTANCE.decisionStore()`
- files: AnilistReview.kt, AnilistReviewRepository.kt, SourceTests.kt
- risk: tier 1 (previsión manual, sin `rsc risk`)
- controls: tests ✅ build ✅ trazabilidad ✅ (criterios del «no» viajero y del deshacer)

## T009/T010 — 2026-12-15
- status: complete (pendiente de revisión independiente, nivel 2)
- red: 6 de 12 pruebas de `DecisionGuardTest` fallaron por aserción con la guardia vacía
- green: `:app:testDebugUnitTest :app:assembleTv` BUILD SUCCESSFUL
- cambio: `DecisionGuard` (nuevo) dentro de `AnimeFuenteStore.put/insertIfAbsent` solo para filas AUTO: descarta el anime rechazado y degrada APLICADO→PENDIENTE con «no» vigente o «por decidir» sin decisión vigente (el anime ya confirmado pasa). `AnilistReview.pending` recibe `rejected` y no vuelve a preguntar un anime rechazado. `decide`/`undo` anotan el registro ANTES de escribir las filas (si no, la guardia descartaría la duda restaurada por `undo`).
- búsqueda de accesos: `setLink`, `setLinkIfAbsent` y las consultas `UPDATE Ficha` solo se llaman desde `AnimeFuenteStore`; `clearAutoLink`/`expireAuto` no escriben enlaces nuevos
- decisión: la marca «por decidir» no se borra al decidir; pesa solo mientras no haya decisión vigente (así `undo` la reactiva sola)
- files: DecisionGuard.kt, FichaTable.kt, UserDB.kt, AnilistReview.kt, AnilistReviewRepository.kt, DecisionGuardTest.kt, SourceTests.kt
- risk: tier 2 (escritura de enlaces) — revisión de `auditor-bee` en curso

## T010 revisión — 2026-12-15
- revisión `auditor-bee`: aprobado con reservas, sin bloqueantes (lectura del árbol; no pudo usar git ni compilar)
- R1 corregida: la guardia ya no devuelve null; un anime rechazado queda como fila AUTO «sin resultado» nivel «rechazado» sin anime (si no, `deleteAuto`+`insertIfAbsent` del emparejado dejaba la ficha sin fila y se repetía la búsqueda). Prueba nueva del flujo borrar+insertar. Plan: «descarta» pasa a «deja como rechazado».
- R3 mitigada a medias: `needsDecision` solo se consulta si no hay ya «no» ni «sí» vigente. Sin medir; el coste por ficha sigue (2 consultas indexadas).
- R2 (AnilistShare borra lo local antes de que la guardia pueda cambiar lo recibido; filas AUTO regenerables; `linksIn` puede contar de más) y N3–N6 (fichas nuevas de una serie, adopciones con una ficha rechazada, puntuación baja degradada, `setLink` sin comprobar origen, re-estampado en emparejado): anotados, sin cambio.
- controls: tests ✅ build ✅

## T011/T012 — 2026-12-15
- status: complete (pendiente de revisión independiente, nivel 2)
- red: 11 de 13 pruebas de `DecisionApplyTest` fallaron por aserción con el esqueleto vacío
- green: `:app:testDebugUnitTest :app:assembleTv` BUILD SUCCESSFUL
- cambio: `DecisionApply` (plan/execute/run/enable): «sí»→usuario, «no»→«rechazado», «deshecho» de un «sí» del usuario→duda «deshecho», par contrario sin fecha fiable→duda «contrario»; ficha ausente no se toca; `execute` relee dentro de la transacción y salta lo cambiado. `KaizenSettings.decisionsApply` (apagado, no está en `SettingsShare.SYNCED`, así que no viaja). `SyncManager.now` llama a `shareDecisions()` en su propio `runCatchingCoop`: `DecisionShare.run` y `DecisionApply.run`, `regroup()` si cambió algún enlace.
- decisión: la marca «por decidir» no se levanta (ver T010): pesa solo sin decisión vigente. El plan decía «se levanta la marca»; efecto equivalente.
- no probado en unidad: el reagrupado real (`regroup`, AC13) se apoya en las pruebas existentes de `CatalogBuilder`/`UserRows`; aquí solo se prueba que el plan lo pide. La orden por ADB para encender el interruptor es T014 (aún no existe: el interruptor no se puede encender).
- files: DecisionApply.kt, KaizenSettings.kt, SyncManager.kt, DecisionApplyTest.kt, DecisionTestSupport.kt
- risk: tier 2 — revisión de `auditor-bee` en curso

## T012 revisión — 2026-12-15
- revisión `auditor-bee`: aprobado con recomendaciones, sin bloqueantes (por lectura; no ejecutó pruebas). Confirma: con el interruptor apagado ninguna ruta cambia enlaces ni reagrupa; `decisionsApply` no viaja (ni `SettingsShare`, ni `SettingsBackup`, `allowBackup=false`) y solo `enable` la enciende; transacción de Room e hilo IO correctos.
- corregido: la guardia también bloquea `aplicado` automático sobre un par sin decidir (si no, el emparejado lo reaplicaba y `DecisionApply` lo degradaba en cada sincronización); pruebas de repetición tras «contrario» y «deshecho» y de «sí» ganador sobre par sin decidir; comentario de `decisionsApply` corregido (la orden por ADB es T014).
- anotado, sin cambio: oscilación posible con `AnilistShare` cuando otro equipo conserva un APLICADO de usuario sobre un «deshecho» (converge con todos los interruptores encendidos; solo reagrupa si el interruptor está encendido); si `regroup()` falla la siguiente pasada no lo reintenta; falta prueba Share→Apply→Share y de pasar por la guardia real en `DecisionApplyTest`; AC13 sin prueba propia de favoritos y vistos; el rollback de Room no se prueba.
- controls: tests ✅ build ✅

## T013/T014 — 2026-12-15
- status: complete (pendiente de revisión independiente, nivel 2)
- red: 6 de 6 pruebas de `OldRejectionsTest` fallaron por aserción con el esqueleto vacío; green con la implementación
- canal ADB: leído `AdbControlReceiver` (acción, permiso DUMP, «Control por ADB» activado, `--ez confirm true`): es el canal reutilizable; no hay pantalla ni ajuste visible nuevo
- cambio: `OldRejections.preview/clean` (`clean` exige `backupConfirmed`, una transacción, elimina solo filas de usuario «sin resultado» sin anime, marca la ficha «por decidir»); consulta nueva `FichaDao.clearOldRejection`; acción `DECISIONS` (`op=status|enable|disable|clean`; `enable` y `clean` exigen `--ez confirm true`); documentada en `docs/wiki/control-por-adb.md` (26 acciones)
- controls: tests ✅ build ✅
- nada se ha ejecutado en ningún equipo: ni `enable` ni `clean`
- risk: tier 2 (borrado de datos del usuario) — revisión de `auditor-bee` en curso

## T014 revisión — 2026-12-15
- revisión `auditor-bee`: aprobado con recomendaciones, sin bloqueantes (por lectura; no compiló ni ejecutó pruebas). Confirma: `enable` y `clean` solo se alcanzan con `--ez confirm true` (y `require` dentro); la consulta `clearOldRejection` y el filtro de Kotlin son el mismo predicado y no tocan un «no» nuevo (auto/«rechazado») ni filas automáticas; `clean` es una transacción de Room, en IO; la ficha «por decidir» queda protegida por la guardia; `AnilistShare` solo exporta/importa APLICADOS, así que el «no» antiguo no viaja.
- anotado para el procedimiento de la limpieza real (T018/T019): antes de `clean`, comparar el recuento `noAntiguos` de `DECISIONS status` con las filas de usuario «sin_resultado» sin anime del `anilist-links.json.gz` bajado a `backups/tv-<fecha>`; la copia útil es la bajada al PC (otro BACKUP sustituye el `.gz` de la TV); «no se probó a restaurarla» (tv.js) → probar la restauración en copia desechable antes (criterio 20).
- anotado: `AnilistLinksBackups.restoreMissing` (sin llamadores hoy) recrearía «no» antiguos desde una copia vieja si se cablea: no cablearla sin filtrarlos; la marca «por decidir» es permanente y solo pesa sin decisión vigente (deshacer la reactiva; intencionado).
- huecos de pruebas, sin cambio: `AdbControlReceiver.decisions`, la consulta SQL contra Room en memoria (el DAO falso la reimplementa), fallo a mitad de `clean`, ciclo completo matcher→duda→decidir. Se cubren con la verificación real (T017+) y la integración Room instrumentada pendiente.

## T016 — 2026-12-15 (cierre, en curso)
- `ship.js push` (sin --audited): rango comprobado, sin datos sensibles, `:app:testDebugUnitTest :app:assembleTv` en verde
- `code_graph.py dead`: 0 candidatos. `unused`: dos restos míos sin uso en producción, eliminados: `DecisionStore.clearNeedsDecision` (y su consulta) y `DecisionGuard.filter` (queda `filterAll`); plan actualizado a la firma real
- falta: auditoría independiente del rango completo con el SHA de `ship.js push`

## T016 auditoría — 2026-12-15
- auditoría independiente del rango completo (`auditor-bee`, por lectura del parche `push-b6e052042.patch`): APROBADO CON RESERVAS, sin bloqueantes. Confirma: la migración solo añade tabla e índice y copia «sí»; los «no» antiguos solo se borran con `DECISIONS clean --ez confirm true`; el fichero nuevo no lo lee ni borra `AnilistShare`; `decisionsApply` solo se enciende con `DECISIONS enable --ez confirm true` y no viaja; sin IPs, correos ni secretos; todo el parche encaja con el alcance; `9.json` coincide con las entidades.
- reservas corregidas: KDoc huérfano de `syncSettings` recolocado y comentario de `decisionsApply` actualizado; `index.md` sin la contradicción «aprobada/sin aprobar».
- reservas aceptadas/anotadas: `--ez confirm true` es una declaración del llamador (el código no ve la copia); la guardia degrada enlaces automáticos aunque el interruptor esté apagado (diseño documentado); migración sin probar con `MigrationTestHelper`; carrera en el fichero de decisiones y oscilación con `AnilistShare` (ya anotadas).
- no verificado por el auditor: SHA del rango, compilación y pruebas (las del autor: verdes), finales de línea.
- como los cambios posteriores alteran el SHA del rango, `ship.js push` pedirá repetir la comprobación antes de publicar.
