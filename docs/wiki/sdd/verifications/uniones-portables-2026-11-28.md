---
type: verification
title: Verificación — uniones-portables — 2026-11-28
description: "Veredicto con evidencia del cierre en el PC de uniones-portables (6.3.0): compuerta de pruebas y compilación, criterios AC1-AC14 y lo que solo se mide en las teles."
tags: [sdd, verification]
timestamp: 2026-11-28T23:30:00Z
topic: sdd
slug: uniones-portables
source_state: SHA_PENDIENTE
---

# Verificación — uniones-portables — 2026-11-28

Alcance: cierre **en el PC**. Nada se ha instalado ni escrito en ninguna tele. Las medidas en equipos reales (T022–T025) están pendientes de validación expresa del usuario.

## Compuerta del stack (Android/Kotlin)

- `node tools/ship.js check` → **PASS**: `:app:testDebugUnitTest` y `:app:assembleTv` verdes (tras el último cambio), sin IPs, usuario ni secretos en el cambio, mapping de R8 guardado.
- `python tools/audit/code_graph.py dead` → 0 candidatos; `unused` → 0 imports sin uso; `dups` → 3 bloques ya existentes (FavoriteAV1/Series, AnilistSeed/CatalogSeed, AnimeSource), ninguno del trabajo de uniones.
- `python tools/backslash.py eol check` → sin cambios de finales de línea.
- Cuatro auditorías independientes (`auditor-bee`, solo lectura) con correcciones y pruebas; informes en `docs/wiki/sdd/progress/uniones-portables.md` y `tmp_calidad/auditoria*`.

## Tareas

T001–T021 hechas (ver progreso). Pendientes y con puerta de validación: T022 (copia previa y prueba de restauración en la Shield), T023 (instalar y migrar), T024 (medir), T025 (BRAVIA desde cero).

## Criterios de aceptación

| AC | Estado | Evidencia o qué falta |
|---|---|---|
| AC1 NAS en cualquier orden, tres reinicios, 0 sospechosos | **Parcial** | PC: `ReproUnionesV3Test` con los ficheros reales, 0 ids movidos en los dos órdenes. Tele: tres reinicios y `audit.py groups` sobre copia nueva (T024). |
| AC2 copias reales del 28-nov, 0 movidos | Cumplido en PC | Regresión con datos reales (T016), 0 grupos sospechosos en 5 568 y 6 024. |
| AC3 orden e idempotencia de la fusión | Cumplido en PC | `RuleStoreTest`, `PartitionTest`. |
| AC4 una separación gana a una unión ajena | Cumplido en PC | `RuleStoreTest`, `KaizenBackupV3Test`, `PartitionTest`. |
| AC5 dos equipos, misma lista de series | **Parcial** | `Partition` es función pura probada; con enlaces reales solo en las teles (T024, T025). |
| AC6 303 favoritos y 6 765 vistos intactos | **Solo tele** | PC: lógica con fakes (`MigrationRunTest`, `SeriesLedgerApplyTest`). Medida real: T024. |
| AC7 uniones y separaciones manuales siguen | Cumplido en PC con fakes; datos reales en tele | `MigrationTest`, `MigrationRunTest`. |
| AC8 informe de migración | Código y pruebas en PC; contenido real en tele | `MigrationRun.report`, `MigrationRunTest`. |
| AC9 sin FATAL/ANR, reagrupado ≤ 68 s | **Solo tele** | Medida en T024. |
| AC10 los seis enlaces de AniList no se quitan otra vez | **Solo tele** | PC: `AnilistShareTest` (lápidas de enlaces). Medida en T024. |
| AC11 `SPLIT` persiste tras sincronizar | **Parcial** | PC: `UserDecisionsTest` (separar por grupos, tope). Sincronizar de verdad: T024. |
| AC12 orden y retrasos de llegada | Cumplido en PC | Pruebas de fusión y de sincronización v3. |
| AC13 BRAVIA desde cero | **Solo tele** | T025. |
| AC14 copia previa y restauración probada antes de migrar | **No demostrado** | Obligatorio antes de T023 (T022). |

## Plan de vuelta atrás

- Código: `git revert` de los commits de uniones-portables (no hay cambio de esquema de Room).
- Datos en la tele: la 6.2.22 **no lee** `rules.json` ni los ficheros de sincronización v3 y reasigna ids por contador; volver a ella pierde las uniones nuevas. La única vuelta atrás real es la copia previa verificada (T022) y `titles.json.v1` (renombrar a `titles.json`).
- No se ejecuta ninguna restauración sin validación propia del usuario.

## Capas no ejecutadas

- **NO-APLICA** — red/seguridad web: el cambio no añade superficie de red.
- **SUSTITUIDA** — `AppMigration.Env` real (marca con `commit`, archivo de `titles.json`, informe): probado con un entorno falso (`MigrationRunTest`); no detecta fallos del sistema de ficheros de Android. Se cubre en T024.
- **SUSTITUIDA** — `UserSeriesRules` y `UserRules` con Android: solo `CoverPick` y la lógica de decisiones se prueban en JVM. No se detecta un fallo de cableado con `App.context`. Se cubre en T024.
- **HERRAMIENTA-AUSENTE** — pruebas instrumentadas (`androidTest`) en dispositivo: compilan, no se han ejecutado.
- **HERRAMIENTA-AUSENTE** — medidas de rendimiento en Shield/BRAVIA (reagrupado, arranque): no se midió nada fuera del PC.
- **SUSTITUIDA** — replica en Basic Memory (`sync_docs.js`): falló por «Timeout de conexión»; pendiente de reintento.

## Hallazgos descartados

- «`REGROUP_LOGIC_VERSION` sin subir» (auditoría 4, M1): descartado. Pasó de 2 a 3 en este trabajo (`git diff 67e8caa~1..HEAD -- CatalogBuilder.kt`) y `RULES_VERSION` es 12; la firma de reagrupado cambia en cualquier equipo.
- «Colisión de ids solo se registra» (B3): conocido y documentado; con 63 bits la probabilidad es ~4e-11 con 28 000 fichas y 0 en datos reales.

## Veredicto: PASS en el PC, con criterios abiertos para las teles

Todo lo comprobable sin equipos está comprobado. AC1, AC5, AC6, AC9, AC10, AC11 (sincronización real), AC13 y AC14 siguen abiertos y se miden en T022–T025 con validación expresa. Listo para pedir validación de esos pasos; no se ha instalado nada.
